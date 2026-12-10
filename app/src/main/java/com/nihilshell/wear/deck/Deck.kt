package com.nihilshell.wear.deck

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import com.nihilshell.wear.core.Http
import com.nihilshell.wear.core.Ipv4
import com.nihilshell.wear.core.TlsPipe
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress

/**
 * The computer as this watch's deck (docs/deck.md in Nihil-Shell): its
 * requests, one at a time, over the way that reaches it. The default network
 * first, on most watches the phone's Bluetooth; when that doesn't reach the
 * computer, Bluetooth LE straight to it, if it is on it and near; then Wi-Fi
 * asked for, and held until [close]. One connection kept open as the deck
 * keeps them (it closes them after 10 s idle), and opened again when it
 * closes. Blocking: off the main thread, and closed there too.
 */
class Deck(private val context: Context, val computer: Computer, private val token: String) : Closeable {
    class Reply(val status: Int, val json: JSONObject?)

    /** The request never got to the computer: the connection failed as it went. */
    private class Unsent(cause: IOException) : IOException(cause)

    /** A connection open to the computer, over a network or Bluetooth. */
    private interface Line : Closeable {
        val input: InputStream

        fun send(method: String, path: String, token: String, body: String?)
    }

    private class Net(private val way: Link, private val open: Link.Open) : Line {
        override val input: InputStream get() = open.socket.inputStream

        override fun send(method: String, path: String, token: String, body: String?) = way.send(open, method, path, token, body)

        override fun close() = open.close()
    }

    private class Air(private val pipe: TlsPipe, private val port: Int) : Line {
        override val input: InputStream get() = pipe.input

        override fun send(method: String, path: String, token: String, body: String?) {
            pipe.output.write(Http.request(method, path, Bluetooth.HOST, port, token, body))
            pipe.output.flush()
        }

        override fun close() = pipe.close()
    }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val store = DeckStore.get(context)
    private var link: Link? = null
    private var line: Line? = null
    private var wifi: Wifi? = null
    private var wifiMissed = 0L
    private var overBluetooth = false
    private var closed = false

    /**
     * One request. On a kept connection that fails, once more on a new one,
     * but a POST only when it never reached the computer: done twice, a toggle
     * undoes itself. [polled]: not a tap, so Bluetooth isn't looked for again
     * once it has missed twice.
     */
    @Synchronized
    fun call(method: String, path: String, body: JSONObject? = null, polled: Boolean = false): Reply {
        if (closed) throw IOException("closed")
        val reused = line != null
        try {
            return ask(method, path, body, polled)
        } catch (e: Exception) {
            drop()
            if (!reused || !(method == "GET" || e is Unsent || e is Http.Unanswered)) throw e
        }
        return try {
            ask(method, path, body, polled)
        } catch (e: Exception) {
            drop()
            throw e
        }
    }

    private fun ask(method: String, path: String, body: JSONObject?, polled: Boolean): Reply {
        val line = connect(polled)
        try {
            line.send(method, path, token, body?.toString())
        } catch (e: IOException) {
            throw Unsent(e)
        }
        val response = Http.read(line.input)
        Http.date(response.headers)?.let { computer.skew = it - System.currentTimeMillis() }
        if (response.headers["connection"].equals("close", ignoreCase = true)) drop()
        return Reply(response.status, runCatching { JSONObject(response.text) }.getOrNull())
    }

    /**
     * The connection: the one open, or a new one over the way that answered
     * before, the default network, Bluetooth, or Wi-Fi.
     */
    private fun connect(polled: Boolean): Line {
        line?.let { return it }
        if (overBluetooth) air(polled)?.let { return it }
        val known = link
        if (known != null) reach(known)?.let { return it }
        connectivity.activeNetwork?.let { network ->
            val default = Link(network, computer.port, computer.pin)
            reach(default)?.let {
                link = default
                return it
            }
        }
        if (!overBluetooth) {
            air(polled)?.let {
                overBluetooth = true
                return it
            }
        }
        // Paired over Bluetooth alone: Wi-Fi would have no address to reach.
        if (addresses().isEmpty()) throw IOException("unreachable")
        val asked = wifi() ?: throw IOException("unreachable")
        val network = asked.await()
        if (network == null) {
            if (asked.spent) {
                asked.close()
                wifi = null
                wifiMissed = SystemClock.elapsedRealtime()
            }
            throw IOException("unreachable")
        }
        val overWifi = Link(network, computer.port, computer.pin)
        val opened = reach(overWifi) ?: throw IOException("unreachable")
        link = overWifi
        return opened
    }

    /** Wi-Fi asked for, or asked again a while after the last request for it ran out. */
    private fun wifi(): Wifi? {
        wifi?.let { return it }
        if (wifiMissed != 0L && SystemClock.elapsedRealtime() - wifiMissed < WIFI_AGAIN) return null
        return Wifi(connectivity).also { wifi = it }
    }

    /** A connection over [way] to the address that answered last, or to the next that does. */
    private fun reach(way: Link): Line? {
        for (address in addresses()) {
            val opened = runCatching { way.open(address) }.getOrNull() ?: continue
            if (computer.last != opened.host) {
                computer.last = opened.host
                store.save(computer)
            }
            overBluetooth = false
            return Net(way, opened).also { line = it }
        }
        return null
    }

    /** A channel straight to the computer, when it said it is on Bluetooth; let go when nothing goes for a while. */
    private fun air(polled: Boolean): Line? {
        val psm = computer.psm ?: return null
        val pipe = Bluetooth.open(context, computer.beacon(), psm, look = !polled) ?: return null
        pipe.idle(Link.READ_TIMEOUT.toLong())
        return Air(pipe, computer.port).also { line = it }
    }

    private fun addresses(): List<InetAddress> =
        (listOfNotNull(computer.last) + computer.hosts).distinct().mapNotNull { text -> Ipv4.parse(text)?.let { InetAddress.getByAddress(it) } }

    private fun drop() {
        line?.close()
        line = null
    }

    /** The connection goes, and the Wi-Fi asked for with it; nothing more goes out. */
    @Synchronized
    override fun close() {
        closed = true
        drop()
        link = null
        overBluetooth = false
        wifi?.close()
        wifi = null
    }

    private companion object {
        const val WIFI_AGAIN = 30_000L
    }
}

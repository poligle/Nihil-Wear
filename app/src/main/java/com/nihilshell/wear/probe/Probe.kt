package com.nihilshell.wear.probe

import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import com.nihilshell.wear.core.Air
import com.nihilshell.wear.core.Ble
import com.nihilshell.wear.core.Http
import com.nihilshell.wear.core.Invitation
import com.nihilshell.wear.core.Ipv4
import com.nihilshell.wear.core.Mdns
import com.nihilshell.wear.core.Report
import com.nihilshell.wear.core.Round
import com.nihilshell.wear.core.Way
import com.nihilshell.wear.deck.Bluetooth
import com.nihilshell.wear.deck.Computer
import com.nihilshell.wear.deck.DeckStore
import com.nihilshell.wear.deck.Farewell
import com.nihilshell.wear.deck.Link
import com.nihilshell.wear.deck.Wifi
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * How this watch reaches the computer. It pairs first when adb left an
 * invitation (tools/watch invite); then the same rounds over the default
 * network, on a watch usually the phone's Bluetooth, over Bluetooth straight
 * to the computer when it is on it, with its speed, and over Wi-Fi asked
 * for; and mDNS while that Wi-Fi is up. Blocking, a few seconds to half a
 * minute: off the main thread. [update] gets each step as it comes.
 */
class Probe(private val context: Context, run: Int, private val update: (Report) -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val store = DeckStore.get(context)
    private var report = Report(run, "running", System.currentTimeMillis(), deviceName(context), Build.VERSION.SDK_INT)

    fun run(): Report {
        publish()
        val text = store.invitation
        val invitation = text?.let { Invitation.parse(it) }
        if (text != null && invitation == null) store.invitation = null
        if (invitation != null && !pair(invitation)) return finish("failed")
        val computer = store.computer
        val token = store.token()
        if (computer == null || token == null) return finish("unpaired")
        val psm = computer.psm
        report = report.copy(computer = computer.name, ble = psm?.let { Way(Airway.BLE) })
        publish()

        // Paired over Bluetooth alone: no address for the default network or Wi-Fi to reach.
        val addressed = addresses(computer).isNotEmpty()
        val active = connectivity.activeNetwork
        report = report.copy(
            default = when {
                active == null -> Way("none", error = "network")
                !addressed -> Way(label(active), error = NO_ADDRESS)
                else -> measure(active, label(active), null, computer, token)
            },
        )
        publish()

        if (psm != null) {
            report = report.copy(ble = air(computer, psm, token))
            publish()
        }

        if (!addressed) {
            report = report.copy(wifi = Way("wifi", error = NO_ADDRESS))
            publish()
            report = report.copy(mdns = discover(null))
            return finish("done")
        }
        Wifi(connectivity).use { wifi ->
            val network = wifi.await()
            if (network == null) {
                report = report.copy(wifi = Way("wifi", error = "unavailable"))
                publish()
            } else {
                report = report.copy(wifi = measure(network, "wifi", wifi.waited, computer, token))
                publish()
            }
            report = report.copy(mdns = discover(network))
        }
        return finish("done")
    }

    // --- Pairing, as the phone does with the QR (docs/deck.md, Pairing) --------------

    private fun pair(invitation: Invitation): Boolean {
        report = report.copy(computer = invitation.name, pairing = "pairing")
        publish()
        val before = store.computer
        val token = before?.let { store.token() }
        val addresses = invitation.hosts.mapNotNull { address(it) }
        val network = connectivity.activeNetwork
        var outcome = if (network != null && addresses.isNotEmpty()) pairOver(network, invitation, addresses) else UNREACHABLE
        if (outcome == UNREACHABLE) outcome = pairOverAir(invitation)
        // Wi-Fi only with an address to reach; Bluetooth's own reason stays if it doesn't either.
        if (outcome in UNTRIED && addresses.isNotEmpty()) {
            val overWifi = Wifi(connectivity).use { wifi -> wifi.await()?.let { pairOver(it, invitation, addresses) } ?: UNREACHABLE }
            if (overWifi != UNREACHABLE) outcome = overWifi
        }
        // The code pairs once and for five minutes: an unreachable computer, one that asks
        // to wait, or Bluetooth not allowed or off on the watch leave it worth another try.
        if (outcome !in UNTRIED && outcome != "wait") store.invitation = null
        // A deck of one computer at a time: the one before forgets this watch too, if it answers.
        if (outcome == "paired" && before != null && token != null) Farewell.send(context, before, token)
        report = report.copy(pairing = outcome)
        return outcome == "paired"
    }

    /** "paired", or why not: wrong, declined, wait (docs/deck.md, Errors), unreachable, or permission or off for Bluetooth. */
    private fun pairOver(network: Network, invitation: Invitation, addresses: List<InetAddress>): String {
        val link = Link(network, invitation.port, invitation.pin)
        for (address in addresses) {
            val open = try {
                link.open(address)
            } catch (e: Exception) {
                continue
            }
            try {
                if (link.ask(open, "GET", "/v1/hello").status != 200) continue
                return paired(invitation, link.ask(open, "POST", "/v1/pair", body = body(invitation)), open.host)
            } catch (e: Exception) {
                continue
            } finally {
                open.close()
            }
        }
        return UNREACHABLE
    }

    /** Over Bluetooth straight to the computer, when its invitation says it is on it: the same two requests. */
    private fun pairOverAir(invitation: Invitation): String {
        val psm = invitation.psm ?: return UNREACHABLE
        if (!Bluetooth.allowed(context)) return "permission"
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return "off"
        val pipe = Bluetooth.open(context, Ble.Beacon(invitation.pin), psm) ?: return UNREACHABLE
        return try {
            pipe.idle(Link.READ_TIMEOUT.toLong())
            if (Bluetooth.ask(pipe, invitation.port, "GET", "/v1/hello").status != 200) return UNREACHABLE
            paired(invitation, Bluetooth.ask(pipe, invitation.port, "POST", "/v1/pair", body(invitation)), null)
        } catch (e: Exception) {
            UNREACHABLE
        } finally {
            pipe.close()
        }
    }

    private fun body(invitation: Invitation) = JSONObject().put("code", invitation.code).put("device", deviceName(context)).put("ble", 2).toString()

    /** What the computer answered to the code: kept with its token when it paired, or why not. */
    private fun paired(invitation: Invitation, reply: Http.Response, host: String?): String {
        val json = runCatching { JSONObject(reply.text) }.getOrNull()
        if (reply.status != 200 || json == null) return json?.optString("error")?.takeIf { it.isNotEmpty() } ?: UNREACHABLE
        val name = json.optString("name").ifEmpty { invitation.name }
        val said = Bluetooth.said(json.optJSONObject("ble"), invitation.pin)
        val psm = if (json.has("ble")) said?.psm else invitation.psm
        val skew = Http.date(reply.headers)?.let { it - System.currentTimeMillis() } ?: 0
        store.save(Computer(name, invitation.pin, invitation.port, invitation.hosts, host, json.optString("device"), psm, said?.key, skew), json.getString("token"))
        return "paired"
    }

    // --- The rounds ------------------------------------------------------------------

    /**
     * [ROUNDS] rounds over [network], at the address that answers first, and a request with the
     * token on top. Each on a Link of its own: a TLS session resumed would cost less than a first tap.
     */
    private fun measure(network: Network, label: String, waited: Long?, computer: Computer, token: String): Way {
        val link = { Link(network, computer.port, computer.pin) }
        val rounds = ArrayList<Round>()
        var used: InetAddress? = null
        var failure: Throwable? = null
        val candidates = addresses(computer)
        while (rounds.size < ROUNDS) {
            var done: Round? = null
            for (address in used?.let { listOf(it) } ?: candidates) {
                try {
                    done = round(link(), address)
                    used = address
                    break
                } catch (e: Exception) {
                    failure = e
                }
            }
            if (done == null) break
            rounds += done
        }
        val at = used ?: return Way(label, waited, error = Link.reason(failure ?: IOException("no address")))
        val host = at.hostAddress
        if (host != null && host != computer.last) {
            computer.last = host
            store.save(computer)
        }
        val cut = if (rounds.size < ROUNDS) failure?.let { Link.reason(it) } else null
        return try {
            Way(label, waited, host, rounds, authorized(link(), at, token, computer), cut)
        } catch (e: Exception) {
            Way(label, waited, host, rounds, error = Link.reason(e))
        }
    }

    /** A new connection, hello on it, and hello again on the same connection. */
    private fun round(link: Link, address: InetAddress): Round = link.open(address).use { open ->
        val start = System.nanoTime()
        val hello = link.ask(open, "GET", "/v1/hello")
        val first = System.nanoTime()
        if (hello.status != 200) throw Link.Refused(hello.status)
        val again = link.ask(open, "GET", "/v1/hello")
        val second = System.nanoTime()
        if (again.status != 200) throw Link.Refused(again.status)
        Round(open.connect, open.handshake, Link.millis(start, first), Link.millis(first, second))
    }

    /** Straight to the computer over Bluetooth: one look, then the rounds, the state and the speed. */
    private fun air(computer: Computer, psm: Int, token: String): Way {
        if (!Bluetooth.allowed(context)) return Way(Airway.BLE, error = "permission")
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return Way(Airway.BLE, error = "off")
        val found = Bluetooth.scan(adapter, computer.beacon()) ?: return Way(Airway.BLE, error = "not-found")
        return Airway.measure(Air(found.after, found.rssi, found.phy), computer.port, token, ROUNDS, { store.learn(it, computer) }) {
            Bluetooth.timed(found.device, psm, computer.pin)
        }
    }

    /** What the deck asks most: the state, with the token, the computer's own work included. */
    private fun authorized(link: Link, address: InetAddress, token: String, computer: Computer): Long = link.open(address).use { open ->
        val start = System.nanoTime()
        val reply = link.ask(open, "GET", "/v1/state?ble=2", token)
        val end = System.nanoTime()
        if (reply.status != 200) throw Link.Refused(reply.status)
        runCatching { JSONObject(reply.text) }.getOrNull()?.let { store.learn(it, computer) }
        Link.millis(start, end)
    }

    // --- mDNS (docs/deck.md, Finding the computer again) -----------------------------

    /** The first _nihil-deck._tcp that resolves, on [network], or on every network when there is none. */
    private fun discover(network: Network?): Mdns {
        val where = if (network == null) "all" else "wifi"
        val nsd = context.getSystemService(NsdManager::class.java) ?: return Mdns(where, error = "unavailable")
        val start = System.nanoTime()
        val found = AtomicReference<Pair<Long, String>?>()
        val resolving = AtomicBoolean(false)
        val done = CountDownLatch(1)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!resolving.compareAndSet(false, true)) return
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = resolving.set(false)

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = info.host?.hostAddress
                        if (host == null) {
                            resolving.set(false)
                            return
                        }
                        found.compareAndSet(null, Link.millis(start, System.nanoTime()) to host)
                        done.countDown()
                    }
                })
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = done.countDown()

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        val started = runCatching { nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, network, context.mainExecutor, listener) }.isSuccess
        if (!started) return Mdns(where, error = "unavailable")
        done.await(MDNS_TIMEOUT, TimeUnit.MILLISECONDS)
        runCatching { nsd.stopServiceDiscovery(listener) }
        val hit = found.get() ?: return Mdns(where, error = "not-found")
        return Mdns(where, hit.first, hit.second)
    }

    // --- The rest --------------------------------------------------------------------

    private fun addresses(computer: Computer): List<InetAddress> =
        (listOfNotNull(computer.last) + computer.hosts).distinct().mapNotNull { address(it) }

    private fun address(text: String): InetAddress? = Ipv4.parse(text)?.let { InetAddress.getByAddress(it) }

    private fun label(network: Network): String {
        val caps = connectivity.getNetworkCapabilities(network) ?: return "none"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bluetooth"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }

    private fun publish() {
        val now = report
        Live.report = now
        update(now)
    }

    private fun finish(state: String): Report {
        report = report.copy(state = state, at = System.currentTimeMillis())
        publish()
        Live.save(context, report)
        return report
    }

    companion object {
        const val ROUNDS = 3
        const val MDNS_TIMEOUT = 6000L
        const val SERVICE = "_nihil-deck._tcp"
        private const val UNREACHABLE = "unreachable"
        const val NO_ADDRESS = "no-address"
        private val UNTRIED = setOf(UNREACHABLE, "permission", "off")
    }
}

/** How the watch calls itself, as the phone does when it pairs: its name in Settings, or its model. */
fun deviceName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

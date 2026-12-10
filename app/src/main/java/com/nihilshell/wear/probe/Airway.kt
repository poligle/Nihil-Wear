package com.nihilshell.wear.probe

import com.nihilshell.wear.core.Air
import com.nihilshell.wear.core.Http
import com.nihilshell.wear.core.Round
import com.nihilshell.wear.core.TlsPipe
import com.nihilshell.wear.core.Way
import com.nihilshell.wear.deck.Bluetooth
import com.nihilshell.wear.deck.Link
import org.json.JSONObject

/**
 * The rounds over Bluetooth straight to the computer, once a look has found it:
 * each on a channel of its own, the last kept for the state and the speed,
 * down and up with GET and POST /v1/probe (docs/deck.md in Nihil-Shell).
 * Blocking: off the main thread.
 */
object Airway {
    const val BYTES = 256 * 1024
    private const val CHUNK = 16 * 1024

    fun measure(found: Air, port: Int, token: String, rounds: Int, learn: (JSONObject) -> Unit, open: () -> Bluetooth.Channel): Way {
        val done = ArrayList<Round>()
        var air = found
        var state: Long? = null
        var error: String? = null
        var channel: Bluetooth.Channel? = null
        try {
            while (done.size < rounds) {
                channel?.close()
                val now = open().also { channel = it }
                now.pipe.idle(Link.READ_TIMEOUT.toLong())
                if (done.isEmpty()) air = air.copy(send = now.send, receive = now.receive)
                val start = System.nanoTime()
                val hello = Bluetooth.ask(now.pipe, port, "GET", "/v1/hello")
                val first = System.nanoTime()
                if (hello.status != 200) throw Link.Refused(hello.status)
                val again = Bluetooth.ask(now.pipe, port, "GET", "/v1/hello")
                val second = System.nanoTime()
                if (again.status != 200) throw Link.Refused(again.status)
                done += Round(now.connect, now.handshake, Link.millis(start, first), Link.millis(first, second))
            }
            val pipe = channel!!.pipe
            val start = System.nanoTime()
            val reply = ask(pipe, port, token, "GET", "/v1/state?ble=2")
            if (reply.status != 200) throw Link.Refused(reply.status)
            state = Link.millis(start, System.nanoTime())
            runCatching { JSONObject(reply.text) }.getOrNull()?.let(learn)
            val down = down(pipe, port, token)
            air = air.copy(down = down)
            // A computer without the probe answered 404: its answer to a big body would end the channel.
            if (down != null) air = air.copy(up = up(pipe, port, token))
        } catch (e: Exception) {
            error = Link.reason(e)
        } finally {
            channel?.close()
        }
        return Way(BLE, rounds = done, state = state, error = error, air = air)
    }

    /** [BYTES] from the computer, in kbit/s; null when it has no probe. */
    private fun down(pipe: TlsPipe, port: Int, token: String): Long? {
        val start = System.nanoTime()
        pipe.output.write(Http.request("GET", "/v1/probe?bytes=$BYTES", Bluetooth.HOST, port, token))
        pipe.output.flush()
        val reply = Http.read(pipe.input, BYTES)
        val end = System.nanoTime()
        if (reply.status == 404) return null
        if (reply.status != 200 || reply.body.size != BYTES) throw Link.Refused(reply.status)
        return kbps(BYTES, start, end)
    }

    /** [BYTES] to the computer, in kbit/s. */
    private fun up(pipe: TlsPipe, port: Int, token: String): Long {
        val start = System.nanoTime()
        pipe.output.write(Http.upload("/v1/probe", Bluetooth.HOST, port, token, BYTES))
        val zeros = ByteArray(CHUNK)
        var left = BYTES
        while (left > 0) {
            val n = minOf(CHUNK, left)
            pipe.output.write(zeros, 0, n)
            left -= n
        }
        pipe.output.flush()
        val reply = Http.read(pipe.input)
        val end = System.nanoTime()
        if (reply.status != 200) throw Link.Refused(reply.status)
        return kbps(BYTES, start, end)
    }

    private fun ask(pipe: TlsPipe, port: Int, token: String, method: String, path: String): Http.Response {
        pipe.output.write(Http.request(method, path, Bluetooth.HOST, port, token))
        pipe.output.flush()
        return Http.read(pipe.input)
    }

    /** Bits a millisecond are kbit/s. */
    fun kbps(bytes: Int, from: Long, to: Long): Long = bytes * 8L * 1_000_000 / maxOf(1L, to - from)

    const val BLE = "ble"
}

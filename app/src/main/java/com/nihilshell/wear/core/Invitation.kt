package com.nihilshell.wear.core

import java.net.URLDecoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * What the computer's pairing QR holds (docs/deck.md in Nihil-Shell, Pairing),
 * handed to the watch by adb instead of a camera:
 * nihil-deck://pair?v=1&name=…&hosts=…&port=…&code=…&pin=…, and ble=…&psm=…
 * when the computer is on Bluetooth (its UUID and its LE channel).
 * Pure Kotlin, tested on the JVM.
 */
class Invitation(val name: String, val hosts: List<String>, val port: Int, val code: String, val pin: String, val psm: Int? = null) {
    companion object {
        private const val PREFIX = "nihil-deck://pair?"
        private val CODE = Regex("[A-HJ-NP-Z2-9]{8}")
        private val PIN = Regex("[A-Za-z0-9_-]{43}")

        /** The invitation in [text], or null when it isn't one a NIHIL computer gives. */
        fun parse(text: String): Invitation? {
            val trimmed = text.trim()
            if (!trimmed.startsWith(PREFIX)) return null
            val params = HashMap<String, String>()
            for (part in trimmed.substring(PREFIX.length).substringBefore('#').split('&')) {
                if (part.isEmpty()) continue
                val key = decode(part.substringBefore('=')) ?: return null
                val value = decode(part.substringAfter('=', "")) ?: return null
                params.putIfAbsent(key, value)
            }
            if (params["v"] != "1") return null
            val hosts = params["hosts"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val port = params["port"]?.toIntOrNull() ?: return null
            val code = params["code"].orEmpty()
            val pin = params["pin"].orEmpty()
            if (hosts.any { Ipv4.parse(it) == null }) return null
            if (port !in 1..65535 || !CODE.matches(code) || !PIN.matches(pin)) return null
            // Over Bluetooth only when the UUID it announces is the one this pin makes.
            val psm = params["psm"]?.toIntOrNull()?.takeIf { it in 0x80..0xFF && params["ble"] == Ble.uuid(pin).toString() }
            if (hosts.isEmpty() && psm == null) return null
            return Invitation(params["name"].orEmpty().ifEmpty { hosts.firstOrNull() ?: "NIHIL" }, hosts, port, code, pin, psm)
        }

        // As the deck writes it: Python's urlencode, a space as "+".
        private fun decode(text: String): String? = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrNull()
    }
}

/** The computer's addresses are IPv4 (docs/deck.md, Pairing): read without any lookup. */
object Ipv4 {
    fun parse(text: String): ByteArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for ((i, part) in parts.withIndex()) {
            if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
            val value = part.toInt()
            if (value > 255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }
}

/**
 * The UUIDs the computer announces itself by over Bluetooth (docs/deck.md in
 * Nihil-Shell, Without a network): one for each epoch of 15 minutes, from the
 * key it gives paired devices, and its pin's while a device not updated needs
 * it. Version 8 UUIDs, with the variant set as RFC 9562 has them.
 */
object Ble {
    const val EPOCH = 900L                  // seconds each UUID of the key's is announced
    private const val PINS = 60_000L        // a device found by the pin's UUID, kept this long
    private val KEY = Regex("[A-Za-z0-9_-]{43}")
    private val INFO = "nihil-deck ble v2\u0000".toByteArray(Charsets.UTF_8)

    /** What the computer is found by: its key's UUIDs, or its pin's without one; skew, its clock less the watch's. */
    class Beacon(val pin: String, val key: ByteArray? = null, val skew: Long = 0)

    /** What the computer says of its Bluetooth: its channel, and the key its UUIDs come from. */
    class Said(val psm: Int, val key: ByteArray?)

    /** The pin's: the first 16 bytes of SHA-256 over "nihil-deck ble", a zero byte and the pin. */
    fun uuid(pin: String): UUID = v8(MessageDigest.getInstance("SHA-256").digest("nihil-deck ble\u0000$pin".toByteArray(Charsets.UTF_8)))

    /** An epoch's: HMAC-SHA256 with the key over "nihil-deck ble v2", a zero byte and the epoch, big-endian. */
    fun uuid(key: ByteArray, epoch: Long): UUID {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        mac.update(INFO)
        return v8(mac.doFinal(ByteBuffer.allocate(8).putLong(epoch).array()))
    }

    private fun v8(hash: ByteArray): UUID {
        hash[6] = ((hash[6].toInt() and 0x0F) or 0x80).toByte()
        hash[8] = ((hash[8].toInt() and 0x3F) or 0x80).toByte()
        val bytes = ByteBuffer.wrap(hash, 0, 16)
        return UUID(bytes.long, bytes.long)
    }

    fun epochOf(unixMillis: Long): Long = Math.floorDiv(unixMillis, EPOCH * 1000)

    /** The epochs looked for, on the computer's clock: this one and the two beside it. */
    fun epochs(unixMillis: Long): List<Long> = epochOf(unixMillis).let { listOf(it - 1, it, it + 1) }.filter { it >= 0 }

    /** Each UUID to look for, with its epoch; the pin's, with -1, only without a key. */
    fun uuids(beacon: Beacon, unixMillis: Long): Map<UUID, Long> {
        val key = beacon.key ?: return mapOf(uuid(beacon.pin) to -1L)
        return epochs(unixMillis + beacon.skew).associateBy { uuid(key, it) }
    }

    /**
     * What the computer says of its Bluetooth ({"psm", "key", "epoch", "uuid"}): the key when
     * its epochs are the ones known here, and the channel if there is a key or the UUID is the pin's.
     */
    fun said(psm: Int, key: String, epoch: Long, uuid: String, pin: String): Said? {
        if (psm !in 0x80..0xFF) return null
        val bytes = key.takeIf { KEY.matches(it) && epoch == EPOCH }
            ?.let { runCatching { Base64.getUrlDecoder().decode(it) }.getOrNull() }?.takeIf { it.size == 32 }
        return Said(psm, bytes).takeIf { bytes != null || uuid == uuid(pin).toString() }
    }

    /** A handshake that failed on the pin: not the computer. One cut short, at the edge of range or busy, may well be. */
    fun impostor(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8).any { it is CertificateException }

    /** How long a device found by an epoch's UUID keeps it: to the epoch's end on the computer's clock. */
    fun lasts(epoch: Long, skew: Long, unixMillis: Long): Long =
        if (epoch < 0) PINS else ((epoch + 1) * EPOCH * 1000 - (unixMillis + skew)).coerceIn(0L, EPOCH * 1000)
}

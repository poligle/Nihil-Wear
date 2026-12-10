package com.nihilshell.wear.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.util.Base64
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/** The rotating UUID, with the vectors of the computer's test_deck.py and of the launcher's tests. */
class BleRotationTest {
    private val key = ByteArray(32) { it.toByte() }
    private val key2 = MessageDigest.getInstance("SHA-256").digest("another key".toByteArray())
    private val pin = "UxUkvmf2BcRUymzV2yJtiwhrxiq9VYmk2jUr4vfOsmg"
    private val text = Base64.getUrlEncoder().withoutPadding().encodeToString(key)

    @Test
    fun vectors() {
        assertEquals("adb45a20-b3d3-8038-9135-e156a8d84e75", Ble.uuid(pin).toString())
        assertEquals("c0544d9a-fc20-827d-af31-7b510328f7af", Ble.uuid(key, 0).toString())
        assertEquals("09aa89f7-be56-8b63-9eb1-bc2efca99439", Ble.uuid(key, 1).toString())
        assertEquals("0aad18c7-6e4b-8e26-bf54-54c6e5498078", Ble.uuid(key, 1996000).toString())
        assertEquals("27c2cb4d-731b-8f61-93a8-d65f07e6aa20", Ble.uuid(key, 1996001).toString())
        assertEquals("b5f9d2df-344e-86ab-8cda-daf8fbcf77bb", Ble.uuid(key, 1L shl 32).toString())
        assertEquals("934d06bf-99a9-8979-aa4f-b21e5ffdedbb", Ble.uuid(key2, 1996000).toString())
    }

    @Test
    fun epochs() {
        assertEquals(0L, Ble.epochOf(0))
        assertEquals(0L, Ble.epochOf(899_999))
        assertEquals(1L, Ble.epochOf(900_000))
        assertEquals(1996000L, Ble.epochOf(1_796_400_000_000))
        assertEquals(1996000L, Ble.epochOf(1_796_400_899_999))
        assertEquals(1996001L, Ble.epochOf(1_796_400_900_000))
        assertEquals(listOf(1995999L, 1996000L, 1996001L), Ble.epochs(1_796_400_000_000))
        assertEquals(listOf(0L, 1L), Ble.epochs(0))
    }

    @Test
    fun theThreeEpochsOnTheComputersClockOrThePinsWithoutAKey() {
        val now = 1_796_400_000_000
        assertEquals(listOf(1995999L, 1996000L, 1996001L).associateBy { Ble.uuid(key, it) }, Ble.uuids(Ble.Beacon(pin, key), now))
        assertEquals(listOf(1995997L, 1995998L, 1995999L), Ble.uuids(Ble.Beacon(pin, key, -20 * 60_000L), now).values.toList())
        assertEquals(mapOf(Ble.uuid(pin) to -1L), Ble.uuids(Ble.Beacon(pin), now))
    }

    @Test
    fun theKeyIsTakenWithItsEpochsAndThePinsUuidWithout() {
        val withKey = Ble.said(129, text, 900, "", pin)!!
        assertEquals(129, withKey.psm)
        assertArrayEquals(key, withKey.key)
        assertNull(Ble.said(129, "", 0, Ble.uuid(pin).toString(), pin)!!.key)
        assertNull(Ble.said(129, text, 600, "", pin))
        assertNull(Ble.said(129, text.dropLast(1), 900, "", pin))
        assertNull(Ble.said(129, "", 0, Ble.uuid(pin.reversed()).toString(), pin))
        assertNull(Ble.said(0, text, 900, "", pin))
    }

    @Test
    fun aDeviceFoundIsKeptToItsEpochsEnd() {
        val start = 1_796_400_000_000
        assertEquals(900_000L, Ble.lasts(1996000, 0, start))
        assertEquals(1_000L, Ble.lasts(1996000, 0, start + 899_000))
        assertEquals(0L, Ble.lasts(1995999, 0, start))
        assertEquals(890_000L, Ble.lasts(1996000, 10_000, start))
        assertEquals(60_000L, Ble.lasts(-1, 0, start))
    }

    @Test
    fun theComputersClockFromItsDate() {
        assertEquals(1_796_400_000_000L, Http.date(mapOf("date" to "Fri, 04 Dec 2026 16:00:00 GMT")))
        assertNull(Http.date(mapOf("date" to "yesterday")))
        assertNull(Http.date(emptyMap()))
    }

    @Test
    fun onlyAPinThatDoesntMatchPassesADeviceOver() {
        val pin = SSLHandshakeException("certificate_unknown").apply { initCause(CertificateException("not this computer")) }
        assertTrue(Ble.impostor(pin))
        assertTrue(Ble.impostor(IOException(pin)))
        // Cut short, at the edge of range, or the computer busy: it may well be the computer.
        assertFalse(Ble.impostor(IOException("closed in the handshake")))
        assertFalse(Ble.impostor(SocketTimeoutException()))
        assertFalse(Ble.impostor(SSLException("Connection reset")))
    }
}

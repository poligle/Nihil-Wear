package com.nihilshell.wear.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class HttpTest {
    @Test
    fun writesARequestTheDeckReads() {
        val bytes = Http.request("POST", "/v1/pair", "192.168.1.20", 64445, null, """{"code":"ABCDEFGH"}""")
        assertEquals(
            "POST /v1/pair HTTP/1.1\r\nHost: 192.168.1.20:64445\r\nConnection: keep-alive\r\n" +
                "Content-Type: application/json\r\nContent-Length: 19\r\n\r\n{\"code\":\"ABCDEFGH\"}",
            String(bytes, Charsets.UTF_8),
        )
    }

    @Test
    fun sendsTheToken() {
        val head = String(Http.request("GET", "/v1/state", "10.0.0.2", 64445, "secret"), Charsets.US_ASCII)
        assertTrue(head.contains("Authorization: Bearer secret\r\n"))
        assertTrue(head.endsWith("\r\n\r\n"))
    }

    @Test
    fun announcesABodyThatFollows() {
        assertEquals(
            "POST /v1/probe HTTP/1.1\r\nHost: nihil:64445\r\nConnection: keep-alive\r\nAuthorization: Bearer secret\r\n" +
                "Content-Type: application/octet-stream\r\nContent-Length: 262144\r\n\r\n",
            String(Http.upload("/v1/probe", "nihil", 64445, "secret", 262144), Charsets.US_ASCII),
        )
    }

    @Test
    fun readsTwoAnswersOnOneConnection() {
        val stream = ByteArrayInputStream(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 28\r\n\r\n" +
                "{\"deck\": 1, \"name\": \"nihil\"}" +
                "HTTP/1.1 401 Unauthorized\r\ncontent-length: 21\r\nConnection: close\r\n\r\n{\"error\": \"unpaired\"}").toByteArray(),
        )
        val first = Http.read(stream)
        assertEquals(200, first.status)
        assertEquals("application/json", first.headers["content-type"])
        assertEquals("{\"deck\": 1, \"name\": \"nihil\"}", first.text)
        val second = Http.read(stream)
        assertEquals(401, second.status)
        assertEquals("{\"error\": \"unpaired\"}", second.text)
        assertEquals("close", second.headers["connection"])
    }

    @Test
    fun readsABodyThatComesInPieces() {
        val whole = "HTTP/1.1 200 OK\r\nContent-Length: 11\r\n\r\nhello there".toByteArray()
        val trickle = object : InputStream() {
            private var at = 0

            override fun read(): Int = if (at < whole.size) whole[at++].toInt() and 0xFF else -1

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at >= whole.size) return -1
                b[off] = whole[at++]
                return 1
            }
        }
        assertEquals("hello there", Http.read(trickle).text)
    }

    @Test(expected = IOException::class)
    fun failsWhenTheConnectionCloses() {
        Http.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 50\r\n\r\nshort".toByteArray()))
    }

    @Test(expected = IOException::class)
    fun refusesWhatIsntHttp() {
        Http.read(ByteArrayInputStream("SSH-2.0-OpenSSH\r\n\r\n".toByteArray()))
    }

    @Test(expected = IOException::class)
    fun refusesAnEnormousBody() {
        Http.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 999999999\r\n\r\n".toByteArray()))
    }

    @Test(expected = Http.Unanswered::class)
    fun tellsAConnectionLetGoBeforeAnswering() {
        Http.read(ByteArrayInputStream(ByteArray(0)))
    }

    @Test
    fun aCutAnswerIsNoUnansweredOne() {
        val error = runCatching { Http.read(ByteArrayInputStream("HTTP/1.1 200".toByteArray())) }.exceptionOrNull()
        assertTrue(error is IOException && error !is Http.Unanswered)
    }

    @Test
    fun refusesAChunkedBody() {
        val stream = ByteArrayInputStream("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n".toByteArray())
        assertFails { Http.read(stream) }
    }

    @Test
    fun refusesALengthThatIsntOne() {
        for (length in listOf("12abc", "-1", "", "+5", "99999999999")) {
            assertFails { Http.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: $length\r\n\r\n{}".toByteArray())) }
        }
    }

    @Test
    fun refusesTwoLengths() {
        assertFails { Http.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nContent-Length: 0\r\n\r\n{}".toByteArray())) }
        assertEquals("{}", Http.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 2\r\ncontent-length: 2\r\n\r\n{}".toByteArray())).text)
    }

    @Test
    fun aBodyNeedsItsLength() {
        assertFails { Http.read(ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n{}".toByteArray())) }
        assertEquals(0, Http.read(ByteArrayInputStream("HTTP/1.1 204 No Content\r\n\r\n".toByteArray())).body.size)
    }

    private fun assertFails(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("expected an IOException, got $error", error is IOException && error !is Http.Unanswered)
    }
}

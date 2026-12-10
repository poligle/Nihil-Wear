package com.nihilshell.wear.core

import java.io.IOException
import java.io.InputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * HTTP/1.1 as the deck speaks it (docs/deck.md in Nihil-Shell, Requests): one
 * request at a time on a connection kept open, JSON bodies with their
 * Content-Length. Written by hand so the test can time each step on one
 * connection. Pure Kotlin, tested on the JVM.
 */
object Http {
    class Response(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
        val text: String get() = String(body, Charsets.UTF_8)
    }

    /** The connection ended before a byte of the answer: the other side had let it go. */
    class Unanswered : IOException("closed before answering")

    /** The time an answer says it was given (Date), in ms since 1970. */
    fun date(headers: Map<String, String>): Long? = headers["date"]?.let {
        runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
    }

    /** A request's bytes: its head and, when there is one, its JSON body. */
    fun request(method: String, path: String, host: String, port: Int, token: String? = null, body: String? = null): ByteArray {
        val content = body?.toByteArray(Charsets.UTF_8)
        val bytes = head(method, path, host, port, token, content?.let { "application/json" to it.size })
        return if (content == null) bytes else bytes + content
    }

    /** The head of a POST whose body of [length] bytes follows it, sent as it goes. */
    fun upload(path: String, host: String, port: Int, token: String?, length: Int): ByteArray =
        head("POST", path, host, port, token, "application/octet-stream" to length)

    private fun head(method: String, path: String, host: String, port: Int, token: String?, content: Pair<String, Int>?): ByteArray {
        val head = StringBuilder()
            .append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            .append("Host: ").append(if (host.contains(':')) "[$host]" else host).append(':').append(port).append("\r\n")
            .append("Connection: keep-alive\r\n")
        if (token != null) head.append("Authorization: Bearer ").append(token).append("\r\n")
        if (content != null) head.append("Content-Type: ").append(content.first).append("\r\nContent-Length: ").append(content.second).append("\r\n")
        head.append("\r\n")
        return head.toString().toByteArray(Charsets.US_ASCII)
    }

    /**
     * One response from [input]: its head a byte at a time, then exactly its
     * Content-Length, so the next response on the same connection starts
     * where this one ends. Without a length to trust it is an error, never an
     * empty body.
     */
    fun read(input: InputStream, limit: Int = 65536): Response {
        val lines = ArrayList<String>()
        val line = StringBuilder()
        var started = false
        while (true) {
            val c = input.read()
            if (c < 0) throw if (started) IOException("closed") else Unanswered()
            started = true
            if (c == '\n'.code) {
                val text = line.toString().trimEnd('\r')
                line.setLength(0)
                if (text.isEmpty()) break
                lines += text
                if (lines.size > 64) throw IOException("head too long")
            } else {
                line.append(c.toChar())
                if (line.length > 8192) throw IOException("head too long")
            }
        }
        val first = lines.firstOrNull() ?: throw IOException("not HTTP")
        if (!first.startsWith("HTTP/1.")) throw IOException("not HTTP")
        val status = first.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not HTTP")
        val headers = HashMap<String, String>()
        for (header in lines.drop(1)) {
            val colon = header.indexOf(':')
            if (colon <= 0) continue
            val name = header.substring(0, colon).trim().lowercase()
            val value = header.substring(colon + 1).trim()
            if (name == "content-length" && headers[name].let { it != null && it != value }) throw IOException("two lengths")
            headers[name] = value
        }
        if ("transfer-encoding" in headers) throw IOException("chunked")
        val length = when {
            "content-length" in headers -> headers.getValue("content-length").let { if (it.all(Char::isDigit)) it.toIntOrNull() else null } ?: throw IOException("bad length")
            status in 100..199 || status == 204 || status == 304 -> 0
            else -> throw IOException("no length")
        }
        if (length > limit) throw IOException("body too long")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) throw IOException("closed")
            read += n
        }
        return Response(status, headers, body)
    }
}

package com.nihilshell.wear.deck

import android.net.Network
import android.util.Base64
import com.nihilshell.wear.core.Http
import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * The way to the computer over one network, the default one or Wi-Fi asked
 * for: TLS that trusts only the certificate whose public key is the pin,
 * checked before anything is sent (docs/deck.md in Nihil-Shell, TLS and the
 * pin), and each step timed. Blocking: off the main thread.
 */
class Link(private val network: Network, private val port: Int, private val pin: String) {

    /** A connection, and how long its TCP and its TLS took, in ms. */
    class Open(val socket: SSLSocket, val host: String, val connect: Long, val handshake: Long) : Closeable {
        override fun close() {
            runCatching { socket.close() }
        }
    }

    /** The computer's answer, when it isn't 200: its status and its word for it. */
    class Refused(val status: Int) : IOException("HTTP $status") {
        val reason: String
            get() = when (status) {
                401 -> "unpaired"
                429 -> "wait"
                else -> "http-$status"
            }
    }

    private val tls: SSLContext by lazy { tls(pin) }

    fun open(address: InetAddress): Open {
        val plain = Socket()
        try {
            network.bindSocket(plain)
            val start = System.nanoTime()
            plain.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT)
            plain.tcpNoDelay = true
            val connected = System.nanoTime()
            val host = address.hostAddress ?: throw IOException("no address")
            val socket = tls.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            socket.soTimeout = READ_TIMEOUT
            // Before the pin is checked the other side is anyone: it has HANDSHAKE in all, however it drips.
            val stop = CLOCK.schedule({ runCatching { plain.close() } }, HANDSHAKE, TimeUnit.MILLISECONDS)
            try {
                socket.startHandshake()
            } finally {
                stop.cancel(false)
            }
            return Open(socket, host, millis(start, connected), millis(connected, System.nanoTime()))
        } catch (e: Exception) {
            runCatching { plain.close() }
            throw e
        }
    }

    fun ask(open: Open, method: String, path: String, token: String? = null, body: String? = null): Http.Response {
        send(open, method, path, token, body)
        return Http.read(open.socket.inputStream)
    }

    fun send(open: Open, method: String, path: String, token: String? = null, body: String? = null) {
        open.socket.outputStream.apply {
            write(Http.request(method, path, open.host, port, token, body))
            flush()
        }
    }

    /** Trusts one public key: the pin's (SHA-256 of its SubjectPublicKeyInfo, base64url). */
    private class Pinned(private val pin: String) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val key = chain.firstOrNull()?.publicKey?.encoded ?: throw CertificateException("none")
            val seen = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(key), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            if (!MessageDigest.isEqual(seen.toByteArray(), pin.toByteArray())) throw CertificateException("not this computer")
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no clients")

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    companion object {
        const val CONNECT_TIMEOUT = 2500
        const val READ_TIMEOUT = 9000
        const val HANDSHAKE = 9000L

        /** Closes what takes too long: a handshake past its time. */
        val CLOCK: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "nihil-deadline").apply { isDaemon = true } }

        fun millis(from: Long, to: Long): Long = (to - from + 500_000) / 1_000_000

        /** TLS that trusts the pin's key alone, over a network or Bluetooth. */
        fun tls(pin: String): SSLContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(Pinned(pin)), null) }

        /**
         * Why a way stopped, in the report's words: pin (not this computer),
         * timeout, unreachable, refused, network (it went away), what the
         * computer answered, or other.
         */
        fun reason(error: Throwable): String {
            var cause: Throwable? = error
            while (cause != null) {
                if (cause is CertificateException) return "pin"
                cause = cause.cause
            }
            val text = error.message.orEmpty()
            return when {
                error is Refused -> error.reason
                error is SocketTimeoutException -> "timeout"
                error is NoRouteToHostException || "ENETUNREACH" in text || "EHOSTUNREACH" in text -> "unreachable"
                "ECONNREFUSED" in text || error is ConnectException -> "refused"
                "EPERM" in text || "ENONET" in text || "Binding socket" in text -> "network"
                else -> "other"
            }
        }
    }
}

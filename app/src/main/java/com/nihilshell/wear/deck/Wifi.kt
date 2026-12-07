package com.nihilshell.wear.deck

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Wi-Fi asked for, as Wear OS wants it for what the phone's Bluetooth can't
 * carry, and held until closed: when it goes and another comes for the same
 * request, the new one. How long it took to come up is part of the network
 * test's answer.
 */
class Wifi(private val connectivity: ConnectivityManager) : Closeable {
    private val start = System.nanoTime()
    private val up = AtomicLong(0L)
    private val network = AtomicReference<Network?>()
    private val done = CountDownLatch(1)

    @Volatile
    private var ended = false
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            this@Wifi.network.set(network)
            up.compareAndSet(0L, System.nanoTime())
            done.countDown()
        }

        override fun onLost(network: Network) {
            this@Wifi.network.compareAndSet(network, null)
        }

        override fun onUnavailable() {
            ended = true
            done.countDown()
        }
    }
    private val asked = runCatching {
        connectivity.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback, TIMEOUT)
    }.isSuccess

    /** Milliseconds until Wi-Fi was up, or null when it didn't come. */
    val waited: Long?
        get() = up.get().takeIf { it != 0L }?.let { Link.millis(start, it) }

    /** None came in time, or it couldn't be asked for: this request is over, and another has to be made. */
    val spent: Boolean
        get() = !asked || ended

    /** Wi-Fi, once it is up, or null when it didn't come up in time or is gone for now. */
    fun await(): Network? {
        if (!asked) return null
        if (!done.await(TIMEOUT + 1000L, TimeUnit.MILLISECONDS)) ended = true
        return network.get()
    }

    override fun close() {
        if (asked) runCatching { connectivity.unregisterNetworkCallback(callback) }
    }

    companion object {
        const val TIMEOUT = 15_000
    }
}

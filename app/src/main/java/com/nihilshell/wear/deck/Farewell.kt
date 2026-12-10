package com.nihilshell.wear.deck

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.nihilshell.wear.core.Ipv4
import java.net.InetAddress

/**
 * The computer this watch was a deck of, told it is forgotten once the watch
 * pairs with another (docs/deck.md in Nihil-Shell, On the device): POST
 * /v1/unpair with its token, over the default network or Bluetooth straight
 * to it. Whether it heard; nothing more is tried when it doesn't answer.
 * Blocking: off the main thread.
 */
object Farewell {
    fun send(context: Context, computer: Computer, token: String): Boolean {
        val network = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork
        if (network != null && over(network, computer, token)) return true
        val psm = computer.psm ?: return false
        val pipe = Bluetooth.open(context, computer.beacon(), psm) ?: return false
        return try {
            pipe.idle(Link.READ_TIMEOUT.toLong())
            heard(Bluetooth.ask(pipe, computer.port, "POST", "/v1/unpair", "{}", token).status)
        } catch (e: Exception) {
            false
        } finally {
            pipe.close()
        }
    }

    fun over(network: Network, computer: Computer, token: String): Boolean {
        val link = Link(network, computer.port, computer.pin)
        val addresses = (listOfNotNull(computer.last) + computer.hosts).distinct().mapNotNull { text -> Ipv4.parse(text)?.let { InetAddress.getByAddress(it) } }
        for (address in addresses) {
            try {
                link.open(address).use { open -> return heard(link.ask(open, "POST", "/v1/unpair", token, "{}").status) }
            } catch (e: Exception) {
                continue
            }
        }
        return false
    }

    /** 401: it had forgotten the watch already. */
    private fun heard(status: Int) = status == 200 || status == 401
}

package com.nihilshell.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import com.nihilshell.wear.core.Invitation
import com.nihilshell.wear.deck.Bluetooth
import com.nihilshell.wear.deck.DeckStore
import com.nihilshell.wear.probe.Live
import com.nihilshell.wear.ui.ProbeView

/**
 * NIHIL on the watch, for now: the network test. It measures as it opens,
 * when tapped, and when tools/watch opens it again, with the screen kept on
 * while it measures: a test from the background would measure what Wear OS
 * lets an app in the background do, not what a tap does.
 */
class ProbeActivity : Activity() {
    private lateinit var view: ProbeView
    private val watcher = { show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = ProbeView(this).apply {
            onTap = { measure() }
            onRotary = {
                Live.rotary++
                rotary = Live.rotary
            }
            rotary = Live.rotary
        }
        setContentView(view)
        Live.watcher = watcher
        if (!askForBluetooth()) measure()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!askForBluetooth()) measure()
    }

    /** An invitation over Bluetooth alone: Wear OS's question for nearby devices first, once. */
    private fun askForBluetooth(): Boolean {
        val store = DeckStore.get(this)
        val invitation = store.invitation?.let { Invitation.parse(it) } ?: return false
        if (invitation.hosts.isNotEmpty() || invitation.psm == null || store.askedBluetooth || Bluetooth.allowed(this)) return false
        store.askedBluetooth = true
        requestPermissions(Bluetooth.PERMISSIONS, REQUEST_BLUETOOTH)
        return true
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQUEST_BLUETOOTH) measure()
    }

    override fun onResume() {
        super.onResume()
        view.requestFocus()
    }

    override fun onDestroy() {
        if (Live.watcher === watcher) Live.watcher = null
        super.onDestroy()
    }

    private fun measure() {
        Live.measure(applicationContext)
        show()
    }

    /** The test as it stands, the one this screen started or one already running. */
    private fun show() {
        if (isDestroyed) return
        Live.report?.let { view.show(it) }
        val running = Live.running
        view.running = running
        if (running) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private companion object {
        const val REQUEST_BLUETOOTH = 3
    }
}

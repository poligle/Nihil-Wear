package com.nihilshell.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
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
        measure()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        measure()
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
}

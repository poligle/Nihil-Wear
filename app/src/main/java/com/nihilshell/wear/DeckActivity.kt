package com.nihilshell.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.nihilshell.wear.deck.Bluetooth
import com.nihilshell.wear.deck.Computer
import com.nihilshell.wear.deck.Deck
import com.nihilshell.wear.deck.DeckStore
import com.nihilshell.wear.ui.DeckView
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The computer's deck on the watch (docs/deck.md in Nihil-Shell): its state
 * every few seconds while it shows, one request for it at a time, and a
 * request for each key and each step of the bezel or the crown. Out of sight
 * it lets go of its connection, and of the Wi-Fi it may have asked for, and
 * nothing more goes out.
 */
class DeckActivity : Activity() {
    private lateinit var view: DeckView
    private lateinit var computer: Computer
    private var token: String? = null
    private var deck: Deck? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var resumed = false
    private var polling = false

    /** Which time the deck showed: what was asked before it went answers no one. */
    @Volatile
    private var session = 0
    private val poll = Runnable { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = DeckStore.get(this)
        val paired = store.computer ?: return pair()
        computer = paired
        view = DeckView(this).apply {
            name = paired.name
            onKey = { key(it) }
            onTurn = { turn(it) }
        }
        setContentView(view)
        // The Keystore, off the main thread.
        worker.execute {
            val key = store.token()
            main.post {
                if (isDestroyed) return@post
                if (key == null) return@post pair()
                token = key
                if (resumed) start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::computer.isInitialized) return
        resumed = true
        view.requestFocus()
        start()
    }

    override fun onPause() {
        resumed = false
        stop()
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun pair() {
        startActivity(Intent(this, ProbeActivity::class.java))
        finish()
    }

    /** A deck of its own each time the screen shows, and its state at once. */
    private fun start() {
        val key = token ?: return
        if (deck != null) return
        session++
        polling = false
        deck = Deck(applicationContext, computer, key)
        main.post(poll)
        askForBluetooth()
    }

    /** What is waiting goes unsent, and the connection goes once what is going is done. */
    private fun stop() {
        session++
        main.removeCallbacks(poll)
        val gone = deck ?: return
        deck = null
        worker.execute { gone.close() }
    }

    /** The state, unless it is being asked already; the next once this one is answered. */
    private fun refresh() {
        if (polling || deck == null) return
        polling = true
        request("GET", "/v1/state", polled = true, after = {
            polling = false
            main.removeCallbacks(poll)
            main.postDelayed(poll, POLL)
        }) {
            learn(it)
            view.state(it)
        }
    }

    /** What the computer says of its Bluetooth, kept: the deck reaches it so when no network does. */
    private fun learn(state: JSONObject?) {
        if (state == null) return
        val psm = Bluetooth.psm(state.optJSONObject("ble"), computer.pin)
        if (psm == computer.psm) return
        computer.psm = psm
        DeckStore.get(this).save(computer)
        askForBluetooth()
    }

    /** Once, when the computer is on Bluetooth: Wear OS's question for nearby devices. */
    private fun askForBluetooth() {
        val store = DeckStore.get(this)
        if (token == null || computer.psm == null || store.askedBluetooth || Bluetooth.allowed(this)) return
        store.askedBluetooth = true
        requestPermissions(Bluetooth.PERMISSIONS, REQUEST_BLUETOOTH)
    }

    private fun key(key: String) {
        when (key) {
            "toggle", "next", "previous" -> request("POST", "/v1/media", JSONObject().put("action", key)) {
                main.removeCallbacks(poll)
                main.postDelayed(poll, 400)
            }
            "caffeine", "night" -> request("POST", "/v1/$key", JSONObject().put("action", "toggle")) { view.toggle(key, it?.optBoolean("on") == true) }
            "lock" -> request("POST", "/v1/lock", JSONObject()) { view.say(getString(R.string.deck_locked, computer.name), false) }
        }
    }

    private fun turn(step: Int) = request("POST", "/v1/volume", JSONObject().put("action", if (step > 0) "up" else "down")) { view.volume(it) }

    /**
     * One request, off the main thread; its answer back on it, while the deck
     * still shows as it was. A tap that waited too long behind another is let go.
     */
    private fun request(method: String, path: String, body: JSONObject? = null, polled: Boolean = false, after: () -> Unit = {}, done: (JSONObject?) -> Unit) {
        val deck = deck ?: return
        val asked = session
        val at = SystemClock.uptimeMillis()
        worker.execute {
            if (session != asked || (!polled && SystemClock.uptimeMillis() - at > STALE)) return@execute
            val outcome = runCatching { deck.call(method, path, body, polled) }
            main.post {
                if (isDestroyed || session != asked) return@post
                val reply = outcome.getOrNull()
                when {
                    reply == null -> {
                        view.reached(false)
                        view.say(getString(R.string.deck_unreachable, computer.name), true)
                    }
                    reply.status == 401 -> return@post forgotten()
                    reply.status in 200..299 -> {
                        view.reached(true)
                        done(reply.json)
                    }
                    else -> {
                        view.reached(true)
                        view.say(getString(R.string.deck_failed, computer.name), true)
                    }
                }
                after()
            }
        }
    }

    /** The computer forgot this watch: so does the watch. */
    private fun forgotten() {
        stop()
        token = null
        DeckStore.get(this).forget()
        view.reached(false)
        view.say(getString(R.string.deck_forgotten, computer.name), true)
        main.postDelayed({ finish() }, 2600)
    }

    companion object {
        private const val POLL = 2500L
        private const val STALE = 2000L
        private const val REQUEST_BLUETOOTH = 3
    }
}

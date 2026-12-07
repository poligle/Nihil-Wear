package com.nihilshell.wear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import com.nihilshell.wear.system.Glyph
import kotlin.math.min

/**
 * The light on the edge, drawn: a run of LEDs on the face's sixty, round the
 * screen's own shape, and only the lit ones, over whatever is under it. Once
 * round in ink for a notification; twice in red for a call, an alarm or a
 * low battery; from the bottom up both sides for the charger.
 */
class HaloView(context: Context) : View(context) {
    private val round = resources.configuration.isScreenRound
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG)
    private var leds = FloatArray(0)
    private var pulse: Glyph.Pulse? = null
    private var start = 0L
    private var done: (() -> Unit)? = null

    fun play(pulse: Glyph.Pulse, done: () -> Unit) {
        this.pulse = pulse
        this.done = done
        start = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        leds = Edge.leds(w, h, round)
    }

    override fun onDraw(canvas: Canvas) {
        val now = pulse ?: return
        if (leds.isEmpty()) {
            postInvalidateOnAnimation()
            return
        }
        val elapsed = SystemClock.uptimeMillis() - start
        val radius = min(width, height) * 0.0085f
        val laps = if (now == Glyph.Pulse.SIGNAL) 2 else 1
        val colour = if (now == Glyph.Pulse.SIGNAL) Nihil.SIGNAL else Nihil.INK
        val sweep = Nihil.motion(SWEEP)
        val rise = Nihil.motion(RISE)
        if (sweep <= 0L || rise <= 0L) {
            // Animations off: the light stays still, lit as long as it would have run.
            val lasts = if (now == Glyph.Pulse.CHARGE) RISE else SWEEP * laps
            if (elapsed >= lasts) return finish()
            for (i in 0 until LEDS) led(canvas, i, colour, 1f, radius)
            postInvalidateDelayed(lasts - elapsed)
            return
        }
        when (now) {
            Glyph.Pulse.CHARGE -> {
                val t = elapsed.toFloat() / rise
                if (t >= 1f) return finish()
                // From the bottom, up both sides, to meet at the top.
                val head = (t * LEDS / 2).toInt()
                for (k in 0 until RUN) {
                    val climbed = head - k
                    if (climbed < 0) continue
                    val alpha = envelope(t) * (RUN - k) / RUN
                    led(canvas, LEDS / 2 + climbed, Nihil.INK, alpha, radius)
                    led(canvas, LEDS / 2 - climbed, Nihil.INK, alpha, radius)
                }
            }
            else -> {
                val t = elapsed.toFloat() / sweep
                if (t >= laps) return finish()
                val lap = t - t.toInt()
                val head = (lap * LEDS).toInt()
                for (k in 0 until RUN) led(canvas, head - k, colour, envelope(lap) * (RUN - k) / RUN, radius)
            }
        }
        postInvalidateOnAnimation()
    }

    /** In and out as the desktop's light: up over the first eighth, down over the last fifth. */
    private fun envelope(t: Float): Float = min(1f, t / 0.12f) * min(1f, (1f - t) / 0.18f).coerceAtLeast(0f)

    private fun led(canvas: Canvas, index: Int, colour: Int, alpha: Float, radius: Float) {
        val i = ((index % LEDS) + LEDS) % LEDS
        dots.color = colour
        dots.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
        canvas.drawCircle(leds[2 * i], leds[2 * i + 1], radius, dots)
    }

    private fun finish() {
        pulse = null
        invalidate()
        done?.invoke()
        done = null
    }

    companion object {
        private const val LEDS = Edge.LEDS
        private const val RUN = 8
        private const val SWEEP = 1100L
        private const val RISE = 1500L
    }
}

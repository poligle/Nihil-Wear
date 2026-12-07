package com.nihilshell.wear.ui

import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The sixty LEDs round the screen's own edge, from the top, clockwise. */
object Edge {
    const val LEDS = 60
    private const val INSET = 0.03f
    private const val CORNER = 0.12f

    /** Where each LED stands: x and y in turn. */
    fun leds(w: Int, h: Int, round: Boolean): FloatArray {
        val size = min(w, h).toFloat()
        val inset = size * INSET
        val out = FloatArray(LEDS * 2)
        if (round) {
            val radius = size / 2f - inset
            for (i in 0 until LEDS) {
                val angle = -Math.PI / 2 + 2 * Math.PI * i / LEDS
                out[2 * i] = (w / 2f + radius * cos(angle)).toFloat()
                out[2 * i + 1] = (h / 2f + radius * sin(angle)).toFloat()
            }
            return out
        }
        val r = size * CORNER
        val box = RectF(inset, inset, w - inset, h - inset)
        val path = Path().apply {
            moveTo(w / 2f, box.top)
            lineTo(box.right - r, box.top)
            arcTo(RectF(box.right - 2 * r, box.top, box.right, box.top + 2 * r), -90f, 90f)
            lineTo(box.right, box.bottom - r)
            arcTo(RectF(box.right - 2 * r, box.bottom - 2 * r, box.right, box.bottom), 0f, 90f)
            lineTo(box.left + r, box.bottom)
            arcTo(RectF(box.left, box.bottom - 2 * r, box.left + 2 * r, box.bottom), 90f, 90f)
            lineTo(box.left, box.top + r)
            arcTo(RectF(box.left, box.top, box.left + 2 * r, box.top + 2 * r), 180f, 90f)
            close()
        }
        val measure = PathMeasure(path, true)
        val point = FloatArray(2)
        for (i in 0 until LEDS) {
            measure.getPosTan(measure.length * i / LEDS, point, null)
            out[2 * i] = point[0]
            out[2 * i + 1] = point[1]
        }
        return out
    }
}

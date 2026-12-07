package com.nihilshell.wear.ui

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What the views measure, apart from Android: pure Kotlin, tested on the JVM. */
object Fit {
    /** A share of the screen's [size], times the watch's font [scale], and never under [floor]. */
    fun text(size: Float, share: Float, scale: Float, floor: Float): Float = max(size * share * scale, floor)

    /** What goes before and after [digits] in [whole], as the language writes it. */
    fun around(whole: String, digits: String): Pair<String, String> {
        val at = whole.indexOf(digits)
        if (at < 0) return "" to ""
        return whole.substring(0, at) to whole.substring(at + digits.length)
    }

    /** Half the width of a round screen of [radius], [dy] from its middle. */
    fun chord(radius: Float, dy: Float): Float = sqrt(max(0f, radius * radius - dy * dy))

    /**
     * Where one key of a row ends and the next begins, given their centres [xs]
     * from the left and their [radii]: half-way, or wider for a key in the
     * middle to be [least] across, as long as it stays off its neighbours.
     */
    fun cells(xs: FloatArray, radii: FloatArray, least: Float): FloatArray {
        val bounds = FloatArray(xs.size - 1) { (xs[it] + xs[it + 1]) / 2f }
        for (i in 1 until xs.size - 1) {
            bounds[i - 1] = min(bounds[i - 1], max(xs[i] - least / 2f, xs[i - 1] + radii[i - 1]))
            bounds[i] = max(bounds[i], min(xs[i] + least / 2f, xs[i + 1] - radii[i + 1]))
        }
        return bounds
    }

    /** Which cell [x] falls in, from the left. */
    fun cell(x: Float, bounds: FloatArray): Int = bounds.count { x >= it }

    /** A row's grey, by how many rows it stands from the middle: ink, dim, muted, then faint. */
    fun shade(distance: Float): Int {
        val d = distance.coerceIn(0f, 3f)
        val steps = intArrayOf(Nihil.INK, Nihil.DIM, Nihil.MUTED, Nihil.FAINT)
        val at = min(2, d.toInt())
        return mix(steps[at], steps[at + 1], d - at)
    }

    /** Rows this close to the middle can be opened: their grey stays at 4.5:1 or more. */
    const val REACH = 2.3f

    /** From [a] towards [b], [t] of the way, channel by channel. */
    fun mix(a: Int, b: Int, t: Float): Int {
        var out = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            out = out or (((x + (y - x) * t).roundToInt() and 0xFF) shl shift)
        }
        return out
    }

    /**
     * Where a step of the bezel or the crown goes: one row on from where the
     * last step was [going], while it is on its way, or else from the row
     * nearest [at]. Within 0 and [last].
     */
    fun aim(going: Int?, at: Float, direction: Int, last: Int): Int =
        ((going ?: at.roundToInt()) + direction).coerceIn(0, max(0, last))
}

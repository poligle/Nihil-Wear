package com.nihilshell.wear.ui

import kotlin.math.max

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
}

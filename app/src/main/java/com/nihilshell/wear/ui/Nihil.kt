package com.nihilshell.wear.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.animation.PathInterpolator

/**
 * NIHIL design tokens: the same palette, type and motion as the desktop
 * (theme/nihil.nix) and the phone. Hierarchy is made with greys; red only
 * interrupts.
 */
object Nihil {
    const val VOID = 0xFF000000.toInt()
    const val SURFACE = 0xFF0E0E0E.toInt()
    const val RAISED = 0xFF1A1A1A.toInt()
    const val LINE = 0xFF2A2A2A.toInt()
    const val OFF = 0xFF333333.toInt()
    const val FAINT = 0xFF5E5E5E.toInt()
    const val MUTED = 0xFF858585.toInt()
    const val DIM = 0xFFA3A3A3.toInt()
    const val CODE = 0xFFE6E6E6.toInt()
    const val INK = 0xFFF2F2F2.toInt()
    const val SIGNAL = 0xFFD71921.toInt()

    /** Text sizes, in sp. */
    object Type {
        const val LABEL = 11f
        const val CAPTION = 12f
        const val SMALL = 13f
        const val BODY = 14f
        const val LARGE = 16f
        const val HEADING = 22f
        const val DISPLAY = 28f
    }

    /** Doto's sizes, in sp. */
    object Dots {
        const val SMALL = 20f
        const val TITLE = 34f
        const val LARGE = 56f
    }

    /** Corner radii, in dp. */
    object Radius {
        const val SMALL = 6f
        const val CONTROL = 8f
        const val ROW = 10f
        const val CARD = 14f
    }

    /** Spacing, in dp. */
    object Space {
        const val ROW_PADDING = 16f
        const val FIELD_PADDING = 12f
        const val GRID_GAP = 6f
    }

    const val FAST = 140L
    const val NORMAL = 240L
    const val DRAWER = 320L
    const val SLOW = 480L
    const val PULSE = 600L

    /** [ms] as the system's animation scale makes it: 0 when animations are off. */
    fun motion(ms: Long): Long = (ms * ValueAnimator.getDurationScale()).toLong()

    /** The desktop's curve, cubic-bezier(0.2, 0, 0, 1). */
    val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)

    /** Wear OS's least sizes: what has to be read, and the rest. */
    const val READ = Type.CAPTION
    const val GLANCE = 10f

    /**
     * A text size in px: a share of the screen's [size], as large as the
     * watch's font size asks, and never under [least] sp.
     */
    fun text(context: Context, size: Float, share: Float, least: Float = READ): Float {
        val resources = context.resources
        val floor = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, least, resources.displayMetrics)
        return Fit.text(size, share, resources.configuration.fontScale, floor)
    }

    fun dp(context: Context, value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

    @Volatile
    private var loaded: Fonts? = null

    fun fonts(context: Context): Fonts =
        loaded ?: synchronized(this) { loaded ?: Fonts(context.applicationContext).also { loaded = it } }

    /** Doto for the dot matrix, Space Grotesk for text, Space Mono for metadata. */
    class Fonts(context: Context) {
        val dot: Typeface = load(context, "Doto-Bold.ttf")
        val sans: Typeface = load(context, "SpaceGrotesk-Regular.ttf")
        val sansMedium: Typeface = load(context, "SpaceGrotesk-Medium.ttf")
        val mono: Typeface = load(context, "SpaceMono-Regular.ttf")

        private fun load(context: Context, name: String): Typeface =
            runCatching { Typeface.createFromAsset(context.assets, "fonts/$name") }.getOrDefault(Typeface.DEFAULT)
    }
}

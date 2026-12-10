package com.nihilshell.wear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import com.nihilshell.wear.R
import com.nihilshell.wear.core.Mdns
import com.nihilshell.wear.core.Report
import com.nihilshell.wear.core.Way
import com.nihilshell.wear.probe.Probe
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The network test on the watch, in the desktop's language: LEDs round the
 * screen's own edge, with light running round them while it measures; each
 * way to the computer a row with its LED (ink when it answered, red when it
 * failed, off before it is measured) and its milliseconds in dots, each as
 * wide as the round screen is where it shows. The bezel or the crown turns
 * it, as a drag does, and a LED on the right edge says where it stands; a
 * tap measures again.
 */
class ProbeView(context: Context) : View(context) {
    var onTap: () -> Unit = {}
    var onRotary: () -> Unit = {}

    var running = false
        set(value) {
            if (value && !field) started = SystemClock.uptimeMillis()
            // Once the run is done and its last report shown, whichever comes first.
            if (!value && field) post(announce)
            field = value
            report?.let { contentDescription = describe(it) }
            invalidate()
        }

    var rotary = 0
        set(value) {
            field = value
            invalidate()
        }

    private var report: Report? = null
    private val fonts = Nihil.fonts(context)
    private val round = resources.configuration.isScreenRound
    private val locale: Locale = resources.configuration.locales[0]
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG)
    private val type = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val factor = ViewConfiguration.get(context).scaledVerticalScrollFactor
    private var leds = FloatArray(0)
    private var started = 0L
    private var offset = 0f
    private var bottom = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private val announce = Runnable { if (!running) announceForAccessibility(contentDescription) }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        setBackgroundColor(Nihil.VOID)
    }

    /** What it measured; once a run is done, a screen reader says it. */
    fun show(report: Report) {
        this.report = report
        contentDescription = describe(report)
        invalidate()
    }

    // --- The edge ----------------------------------------------------------------------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        leds = Edge.leds(w, h, round)
    }

    /**
     * Every LED is there, the unlit ones faintly; while it measures, a run of
     * light goes round them, or, with animations off, they are all lit.
     */
    private fun edge(canvas: Canvas, size: Float) {
        val radius = size * LED_RADIUS
        val lap = Nihil.motion(LAP)
        val head = if (running && lap > 0L) (((SystemClock.uptimeMillis() - started) % lap) * LEDS / lap).toInt() else -1
        for (i in 0 until LEDS) {
            val behind = if (head < 0) RUN else (head - i + LEDS) % LEDS
            if (running && lap <= 0L) {
                dots.color = Nihil.INK
            } else if (behind < RUN) {
                dots.color = Nihil.INK
                dots.alpha = 255 * (RUN - behind) / RUN
            } else {
                dots.color = Nihil.OFF
            }
            canvas.drawCircle(leds[2 * i], leds[2 * i + 1], radius, dots)
        }
    }

    // --- The content -------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        if (leds.isNotEmpty()) edge(canvas, size)
        canvas.save()
        canvas.translate(0f, -offset)
        bottom = content(canvas, size, width / 2f, height / 2f - size * TOP)
        canvas.restore()
        position(canvas, size)
        if (running && Nihil.motion(LAP) > 0L) postInvalidateOnAnimation()
    }

    /** How far it scrolls: until its end is well inside the edge. */
    private fun room(size: Float): Float = max(0f, bottom - (height / 2f + size * END))

    /** Where it stands, while there is more than fits: one of the eight LEDs on the right, in ink. */
    private fun position(canvas: Canvas, size: Float) {
        val room = room(size)
        if (leds.isEmpty() || room <= 0f) return
        val lit = SIDE_FIRST + ((offset / room).coerceIn(0f, 1f) * (SIDE - 1)).roundToInt()
        dots.color = Nihil.INK
        canvas.drawCircle(leds[2 * lit], leds[2 * lit + 1], size * LED_RADIUS, dots)
    }

    /** How wide what lies between [top] and [bottom] can be, on a round screen where it shows now. */
    private fun span(size: Float, top: Float, bottom: Float): Float {
        if (!round) return size * WIDTH
        val middle = height / 2f + offset
        val dy = max(abs(top - middle), abs(bottom - middle))
        return max(0f, min(Fit.chord(size / 2f, dy) * 2f - size * 0.16f, size * WIDTH))
    }

    /** Everything under the edge, from [top] down: where it ends. */
    private fun content(canvas: Canvas, size: Float, cx: Float, top: Float): Float {
        val now = report
        var y = line(canvas, context.getString(R.string.probe_title), fonts.sans, Nihil.text(context, size, 0.0625f), Nihil.DIM, size, cx, top)
        val message = message(now)
        if (message != null) {
            y = say(canvas, message.first, message.second, size, cx, y + size * 0.03f)
            return footer(canvas, size, cx, y + size * 0.02f)
        }
        y = line(canvas, now?.computer.orEmpty(), fonts.sansMedium, Nihil.text(context, size, 0.068f), Nihil.INK, size, cx, y + size * 0.01f)
        y += size * 0.02f
        y = way(canvas, size, cx, y, now?.default, network(now?.default?.network))
        now?.ble?.let {
            y = way(canvas, size, cx, y, it, context.getString(R.string.net_bluetooth))
            y = speed(canvas, size, cx, y, it)
        }
        y = way(canvas, size, cx, y, now?.wifi, context.getString(R.string.net_wifi))
        y = mdns(canvas, size, cx, y, now?.mdns)
        y = turns(canvas, size, cx, y)
        return footer(canvas, size, cx, y + size * 0.02f)
    }

    private fun way(canvas: Canvas, size: Float, cx: Float, y: Float, way: Way?, label: String): Float {
        val ms = context.getString(R.string.unit_ms)
        if (way == null || way.pending) return row(canvas, size, cx, y, Nihil.OFF, label, null, null, null, false)
        if (way.error == Probe.NO_ADDRESS) return row(canvas, size, cx, y, Nihil.OFF, label, null, null, error(way.error), false)
        val cold = way.cold ?: return row(canvas, size, cx, y, Nihil.SIGNAL, label, null, null, error(way.error), true)
        if (way.error != null) return row(canvas, size, cx, y, Nihil.SIGNAL, label, cold, ms, error(way.error), true)
        val warm = way.warm ?: cold
        val waited = way.waited
        val air = way.air
        val detail = when {
            waited != null -> context.getString(R.string.detail_wifi, seconds(waited), warm)
            air != null -> context.getString(R.string.detail_air, warm, air.rssi)
            else -> context.getString(R.string.detail_warm, warm)
        }
        return row(canvas, size, cx, y, Nihil.INK, label, cold, ms, detail, false)
    }

    /** How fast Bluetooth straight to the computer is: down in dots, up under it; not there when it wasn't reached. */
    private fun speed(canvas: Canvas, size: Float, cx: Float, y: Float, ble: Way): Float {
        val label = context.getString(R.string.probe_speed)
        val air = ble.air
        val down = air?.down
        if (air == null || down == null) return if (ble.pending || ble.cold != null) row(canvas, size, cx, y, Nihil.OFF, label, null, null, null, false) else y
        val up = air.up?.let { context.getString(R.string.detail_up, it) }
        return row(canvas, size, cx, y, Nihil.INK, label, down, context.getString(R.string.unit_kbps), up, false)
    }

    private fun mdns(canvas: Canvas, size: Float, cx: Float, y: Float, mdns: Mdns?): Float {
        val label = context.getString(R.string.mdns)
        if (mdns == null) return row(canvas, size, cx, y, Nihil.OFF, label, null, null, null, false)
        val found = mdns.found ?: return row(canvas, size, cx, y, Nihil.SIGNAL, label, null, null, error(mdns.error), true)
        return row(canvas, size, cx, y, Nihil.INK, label, found, context.getString(R.string.unit_ms), mdns.address, false)
    }

    /** Whether the bezel or the crown reaches this app: the turns it has had while open. */
    private fun turns(canvas: Canvas, size: Float, cx: Float, y: Float): Float {
        val label = context.getString(R.string.rotary)
        return if (rotary == 0) {
            row(canvas, size, cx, y, Nihil.OFF, label, 0, null, null, false)
        } else {
            row(canvas, size, cx, y, Nihil.INK, label, rotary.toLong(), null, context.getString(R.string.rotary_ok), false)
        }
    }

    /**
     * One row: its LED, its name, its value in dots with its unit after it, and
     * a line under it, the rest of the numbers or, in ink, what went wrong.
     */
    private fun row(canvas: Canvas, size: Float, cx: Float, y: Float, led: Int, label: String, value: Long?, unit: String?, detail: String?, failed: Boolean): Float {
        val nameSize = Nihil.text(context, size, 0.0625f)
        val digitSize = Nihil.text(context, size, 0.085f)
        val baseline = y + digitSize
        val wide = span(size, y, baseline + nameSize)
        val left = cx - wide / 2f
        val right = cx + wide / 2f
        val indent = left + size * 0.045f
        dots.color = led
        canvas.drawCircle(left + size * LED, baseline - nameSize * 0.32f, size * LED, dots)

        var x = right
        if (value == null) {
            pen(fonts.sans, nameSize, Nihil.MUTED)
            x -= type.measureText(DASH)
            canvas.drawText(DASH, x, baseline, type)
        } else {
            if (unit != null) {
                pen(fonts.mono, Nihil.text(context, size, 0.052f, Nihil.GLANCE), Nihil.MUTED)
                x -= type.measureText(unit)
                canvas.drawText(unit, x, baseline, type)
                x -= size * 0.014f
            }
            val digits = value.toString()
            pen(fonts.dot, digitSize, Nihil.INK)
            x -= type.measureText(digits)
            canvas.drawText(digits, x, baseline, type)
        }

        pen(fonts.sans, nameSize, Nihil.INK)
        val name = TextUtils.ellipsize(label, type, max(0f, x - indent - size * 0.02f), TextUtils.TruncateAt.END)
        canvas.drawText(name, 0, name.length, indent, baseline, type)

        if (detail == null) return baseline + nameSize * 0.6f
        if (failed) {
            pen(fonts.sans, nameSize, Nihil.INK)
            val layout = wrap(detail, (right - indent).toInt(), Layout.Alignment.ALIGN_NORMAL)
            val top = baseline + nameSize * 0.45f
            canvas.save()
            canvas.translate(indent, top)
            layout.draw(canvas)
            canvas.restore()
            return top + layout.height + nameSize * 0.3f
        }
        val detailSize = Nihil.text(context, size, 0.052f, Nihil.GLANCE)
        pen(fonts.mono, detailSize, Nihil.MUTED)
        val shown = TextUtils.ellipsize(detail, type, right - indent, TextUtils.TruncateAt.END)
        val under = baseline + detailSize * 1.3f
        canvas.drawText(shown, 0, shown.length, indent, under, type)
        return under + detailSize * 0.3f
    }

    /** Text over as many lines as it needs, two at most, cut at the end. */
    private fun wrap(text: String, width: Int, alignment: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, type, max(1, width))
            .setAlignment(alignment)
            .setLineSpacing(0f, 1.1f)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    /** A line, centred and cut to fit: where it ends. */
    private fun line(canvas: Canvas, text: String, typeface: Typeface, textSize: Float, color: Int, size: Float, cx: Float, y: Float): Float {
        pen(typeface, textSize, color)
        val baseline = y + textSize
        val shown = TextUtils.ellipsize(text, type, span(size, y, baseline), TextUtils.TruncateAt.END)
        canvas.drawText(shown, 0, shown.length, cx - type.measureText(shown, 0, shown.length) / 2f, baseline, type)
        return baseline + textSize * 0.4f
    }

    /** A message in place of the rows; what went wrong in ink, with a red LED before it. */
    private fun say(canvas: Canvas, message: String, failed: Boolean, size: Float, cx: Float, y: Float): Float {
        val textSize = Nihil.text(context, size, 0.0625f)
        pen(fonts.sans, textSize, if (failed) Nihil.INK else Nihil.DIM)
        val space = if (failed) size * 0.045f else 0f
        val width = (span(size, y, y + textSize * 3.5f) - space).toInt()
        val layout = StaticLayout.Builder.obtain(message, 0, message.length, type, max(1, width))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.1f)
            .build()
        val left = cx - width / 2f + space / 2f
        if (failed && layout.lineCount > 0) {
            dots.color = Nihil.SIGNAL
            val first = left + layout.getLineLeft(0) - space
            canvas.drawCircle(first + size * LED, y + layout.getLineBaseline(0) - textSize * 0.32f, size * LED, dots)
        }
        canvas.save()
        canvas.translate(left, y)
        layout.draw(canvas)
        canvas.restore()
        return y + layout.height
    }

    /** While it measures, it says so. */
    private fun footer(canvas: Canvas, size: Float, cx: Float, y: Float): Float =
        if (running) line(canvas, context.getString(R.string.probe_measuring), fonts.mono, Nihil.text(context, size, 0.052f, Nihil.GLANCE), Nihil.MUTED, size, cx, y) else y

    private fun pen(typeface: Typeface, textSize: Float, color: Int) {
        type.typeface = typeface
        type.textSize = textSize
        type.color = color
    }

    // --- Words ---------------------------------------------------------------------------

    /** The message that takes the rows' place: not paired, pairing, or why pairing failed. */
    private fun message(now: Report?): Pair<String, Boolean>? {
        if (now == null) return null
        val name = now.computer.orEmpty()
        return when {
            now.state == "unpaired" -> context.getString(R.string.probe_unpaired) to false
            now.state == "failed" -> context.getString(
                when (now.pairing) {
                    "wrong" -> R.string.probe_pair_wrong
                    "declined" -> R.string.probe_pair_declined
                    "wait" -> R.string.probe_pair_wait
                    "permission" -> R.string.probe_pair_permission
                    "off" -> R.string.probe_pair_off
                    else -> R.string.probe_pair_unreachable
                },
                name,
            ) to true
            now.pairing == "pairing" -> context.getString(R.string.probe_pairing, name) to false
            else -> null
        }
    }

    private fun network(name: String?): String = context.getString(
        when (name) {
            null -> R.string.net_default
            "bluetooth" -> R.string.net_bluetooth
            "wifi" -> R.string.net_wifi
            "cellular" -> R.string.net_cellular
            "ethernet" -> R.string.net_ethernet
            "none" -> R.string.net_none
            else -> R.string.net_other
        },
    )

    private fun error(reason: String?): String = when (reason) {
        "timeout" -> context.getString(R.string.error_timeout)
        "refused" -> context.getString(R.string.error_refused)
        "unreachable" -> context.getString(R.string.error_unreachable)
        "pin" -> context.getString(R.string.error_pin)
        "unpaired" -> context.getString(R.string.error_unpaired)
        "wait" -> context.getString(R.string.error_wait)
        "unavailable" -> context.getString(R.string.error_unavailable)
        "network" -> context.getString(R.string.error_network)
        "not-found" -> context.getString(R.string.error_not_found)
        "permission" -> context.getString(R.string.error_permission)
        "off" -> context.getString(R.string.error_off)
        Probe.NO_ADDRESS -> context.getString(R.string.error_no_address)
        else -> context.getString(R.string.error_other, reason ?: "?")
    }

    private fun seconds(ms: Long): String = String.format(locale, "%.1f", ms / 1000.0)

    /** What a screen reader says: the same as the screen, in one breath. */
    private fun describe(now: Report): String {
        val parts = arrayListOf(context.getString(R.string.probe_title))
        if (running) parts += context.getString(R.string.probe_measuring)
        message(now)?.let {
            parts += it.first
            return parts.joinToString(". ")
        }
        now.computer?.let { parts += it }
        val ms = context.getString(R.string.unit_ms)
        fun said(value: Long?, reason: String?): String =
            listOfNotNull(value?.let { "$it $ms" }, if (reason != null || value == null) error(reason) else null).joinToString(", ")
        now.default?.let { parts += network(it.network) + ": " + said(it.cold, it.error) }
        now.ble?.takeUnless { it.pending }?.let { ble ->
            parts += context.getString(R.string.net_bluetooth) + ": " + said(ble.cold, ble.error)
            val air = ble.air
            if (air?.down != null) {
                val down = "${air.down} " + context.getString(R.string.unit_kbps)
                parts += context.getString(R.string.probe_speed) + ": " + listOfNotNull(down, air.up?.let { context.getString(R.string.detail_up, it) }).joinToString(", ")
            }
        }
        now.wifi?.let { parts += context.getString(R.string.net_wifi) + ": " + said(it.cold, it.error) }
        now.mdns?.let { parts += context.getString(R.string.mdns) + ": " + said(it.found, it.error) }
        parts += context.getString(R.string.rotary) + ": " + if (rotary == 0) "0" else "$rotary, " + context.getString(R.string.rotary_ok)
        return parts.joinToString(". ")
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.probe_measure)))
        val room = room(min(width, height).toFloat())
        info.isScrollable = room > 0f
        if (offset > 0f) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (offset < room) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_CLICK -> performClick()
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> true.also { scroll(height * 0.4f) }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> true.also { scroll(-height * 0.4f) }
        else -> super.performAccessibilityAction(action, arguments)
    }

    // --- Touch and turns -----------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                lastY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.y - downY) > slop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    scroll(lastY - event.y)
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP -> if (!dragging) performClick()
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap()
        return true
    }

    /** The crown, a rotating bezel or a touch bezel: Wear OS gives them all as the same scroll. */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            scroll(-event.getAxisValue(MotionEvent.AXIS_SCROLL) * factor)
            onRotary()
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun scroll(dy: Float) {
        offset = (offset + dy).coerceIn(0f, room(min(width, height).toFloat()))
        invalidate()
    }

    companion object {
        private const val LEDS = Edge.LEDS
        private const val RUN = 7
        private const val LAP = 1200L
        private const val LED_RADIUS = 0.0075f
        private const val TOP = 0.41f
        private const val END = 0.34f
        private const val SIDE = 8
        private const val SIDE_FIRST = Edge.LEDS / 4 - SIDE / 2
        private const val WIDTH = 0.68f
        private const val LED = 0.012f
        private const val DASH = "—"
    }
}

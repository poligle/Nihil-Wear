package com.nihilshell.wear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeProvider
import com.nihilshell.wear.R
import com.nihilshell.wear.core.Turns
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The computer's deck on the watch: what plays and its keys; the bezel or
 * the crown turns the volume, which the LEDs round the edge show, as the
 * desktop's light goes round its frame; the computer's caffeine, night light
 * and lock under it, caffeine and night light lit in ink while they are on. A
 * LED before the computer's name says whether it answers; what went wrong is
 * said in ink, with a red LED before it.
 */
class DeckView(context: Context) : View(context) {
    var name = ""
    var onKey: (String) -> Unit = {}
    var onTurn: (Int) -> Unit = {}

    private var title: String? = null
    private var artist: String? = null
    private var playing = false
    private var level: Int? = null
    private var muted = false
    private val on = HashMap<String, Boolean>()
    private var answered: Boolean? = null
    private var message: String? = null
    private var failed = false
    private var until = 0L
    private var announced: String? = null
    private var pressed: String? = null

    private val fonts = Nihil.fonts(context)
    private val round = resources.configuration.isScreenRound
    private var leds = FloatArray(0)
    private val type = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glyph = Path()
    private val config = ViewConfiguration.get(context)
    private val turns = Turns(STEP)
    private val keys = LinkedHashMap<String, FloatArray>()
    private val icons: Map<String, Drawable?> = mapOf(
        "caffeine" to context.getDrawable(R.drawable.mdi_coffee),
        "night" to context.getDrawable(R.drawable.mdi_night),
        "lock" to context.getDrawable(R.drawable.mdi_lock),
    )
    private var downX = 0f
    private var downY = 0f
    private val places = HashMap<Int, RectF>()
    private val access = Access()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Nihil.VOID)
    }

    /** GET /v1/state as the deck answers it (docs/deck.md). */
    fun state(json: JSONObject?) {
        val media = json?.optJSONObject("media")
        title = media?.optString("title")?.takeIf { it.isNotBlank() }
        artist = media?.optString("artist")?.takeIf { it.isNotBlank() }
        playing = media?.optBoolean("playing") == true
        volume(json?.optJSONObject("volume"))
        if (json != null) {
            on["caffeine"] = json.optBoolean("caffeine")
            on["night"] = json.optBoolean("night")
        }
        invalidate()
        access.changed()
    }

    fun volume(json: JSONObject?) {
        level = json?.takeIf { it.has("level") }?.optInt("level")
        muted = json?.optBoolean("muted") == true
        invalidate()
        access.changed()
        access.changed(VOLUME)
    }

    fun toggle(key: String, lit: Boolean) {
        on[key] = lit
        invalidate()
        access.changed()
        access.changed(KEYS.indexOf(key) + FIRST_KEY)
    }

    fun reached(ok: Boolean) {
        answered = ok
        if (ok) announced = null
        invalidate()
        access.changed()
    }

    /** A sentence for a while in place of what plays; [failed] puts a red LED before it. */
    fun say(text: String, failed: Boolean) {
        message = text
        this.failed = failed
        until = SystemClock.uptimeMillis() + SAY
        invalidate()
        postInvalidateDelayed(SAY + 20)
        // Said once, not again at each poll while it stays the same.
        if (text != announced) announceForAccessibility(text)
        announced = text
        access.changed()
        postDelayed({ access.changed() }, SAY + 20)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        leds = Edge.leds(w, h, round)
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        edge(canvas, size)

        // What plays, or what there is to say, from the artist's line up.
        val saying = message?.takeIf { SystemClock.uptimeMillis() < until }
        val artistSize = Nihil.text(context, size, 0.052f, Nihil.GLANCE)
        val titleSize = Nihil.text(context, size, 0.064f)
        val sayingSize = Nihil.text(context, size, 0.0625f)
        val artistLine = cy - size * 0.1f
        val titleLine = min(cy - size * 0.165f, artistLine - artistSize * 1.05f - titleSize * 0.25f)
        place(PLAYING, cx - size * 0.33f, titleLine - titleSize, cx + size * 0.33f, artistLine + artistSize * 0.3f)
        if (saying != null) {
            centred(canvas, saying, fonts.sans, sayingSize, if (failed) Nihil.INK else Nihil.DIM, size * 0.66f, cx, titleLine + sayingSize * 0.4f, if (failed) Nihil.SIGNAL else 0)
        } else {
            centred(canvas, title ?: context.getString(R.string.deck_nothing), fonts.sansMedium, titleSize, if (title != null) Nihil.INK else Nihil.MUTED, size * 0.66f, cx, titleLine)
            artist?.let { centred(canvas, it, fonts.mono, artistSize, Nihil.MUTED, size * 0.6f, cx, artistLine) }
        }

        // The computer, with whether it answers: in ink when it doesn't.
        val nameSize = Nihil.text(context, size, 0.0625f)
        val nameLine = min(cy - size * 0.3f, titleLine - titleSize - nameSize * 0.3f)
        val led = when (answered) {
            true -> Nihil.INK
            false -> Nihil.SIGNAL
            null -> Nihil.OFF
        }
        place(NAME, cx - size * 0.25f, nameLine - nameSize, cx + size * 0.25f, nameLine + nameSize * 0.3f)
        centred(canvas, name, fonts.sans, nameSize, if (answered == false) Nihil.INK else Nihil.DIM, size * 0.5f, cx, nameLine, led)

        // The music's keys.
        keys.clear()
        key(canvas, "previous", cx - size * 0.2f, cy + size * MUSIC, size * 0.062f, size)
        key(canvas, "toggle", cx, cy + size * MUSIC, size * 0.085f, size)
        key(canvas, "next", cx + size * 0.2f, cy + size * MUSIC, size * 0.062f, size)

        volume(canvas, size, cx, cy + size * 0.2f)
        place(VOLUME, cx - size * 0.25f, cy + size * 0.13f, cx + size * 0.25f, cy + size * 0.215f)

        // The computer's caffeine, night light and lock.
        key(canvas, "caffeine", cx - size * 0.2f, cy + size * SWITCHES, size * 0.068f, size)
        key(canvas, "night", cx, cy + size * SWITCHES, size * 0.068f, size)
        key(canvas, "lock", cx + size * 0.2f, cy + size * SWITCHES, size * 0.068f, size)
    }

    /** The volume: its number in dots and its unit as the language writes it, or muted. */
    private fun volume(canvas: Canvas, size: Float, cx: Float, y: Float) {
        val now = level
        val small = Nihil.text(context, size, 0.0625f)
        if (muted || now == null) {
            val text = if (muted) context.getString(R.string.deck_muted) else DASH
            return centred(canvas, text, if (muted) fonts.mono else fonts.sans, small, Nihil.MUTED, size * 0.5f, cx, y)
        }
        val digits = now.toString()
        val whole = context.getString(R.string.deck_volume_level, now)
        val (before, after) = Fit.around(whole, digits)
        val unit = Nihil.text(context, size, 0.052f, Nihil.GLANCE)
        pen(fonts.mono, unit, Nihil.MUTED)
        val beforeWidth = type.measureText(before)
        val afterWidth = type.measureText(after)
        pen(fonts.dot, Nihil.text(context, size, 0.07f), Nihil.INK)
        val digitsWidth = type.measureText(digits)
        var x = cx - (beforeWidth + digitsWidth + afterWidth) / 2f
        canvas.drawText(digits, x + beforeWidth, y, type)
        pen(fonts.mono, unit, Nihil.MUTED)
        canvas.drawText(before, x, y, type)
        x += beforeWidth + digitsWidth
        canvas.drawText(after, x, y, type)
    }

    /** The volume as LEDs round the edge, from the top: lit to its level, unless muted. */
    private fun edge(canvas: Canvas, size: Float) {
        if (leds.isEmpty()) return
        val lit = if (muted) 0 else ((level ?: 0) * LEDS / 100f).roundToInt()
        for (i in 0 until LEDS) {
            dots.color = if (i < lit) Nihil.INK else Nihil.OFF
            canvas.drawCircle(leds[2 * i], leds[2 * i + 1], size * 0.0075f, dots)
        }
    }

    private fun place(id: Int, left: Float, top: Float, right: Float, bottom: Float) {
        places.getOrPut(id) { RectF() }.set(left, top, right, bottom)
    }

    private fun key(canvas: Canvas, name: String, x: Float, y: Float, radius: Float, size: Float) {
        keys[name] = floatArrayOf(x, y, radius)
        place(KEYS.indexOf(name) + FIRST_KEY, x - radius, y - radius, x + radius, y + radius)
        val down = pressed == name
        val lit = on[name] == true
        ring.strokeWidth = size * 0.006f
        ring.color = if (down || lit) Nihil.INK else Nihil.LINE
        dots.color = when {
            lit && down -> Nihil.DIM
            lit -> Nihil.INK
            down -> Nihil.RAISED
            else -> Nihil.SURFACE
        }
        canvas.drawCircle(x, y, radius, dots)
        canvas.drawCircle(x, y, radius, ring)
        val icon = icons[name]
        if (icon != null) {
            val half = (radius * 0.55f).roundToInt()
            icon.setBounds((x - half).roundToInt(), (y - half).roundToInt(), (x + half).roundToInt(), (y + half).roundToInt())
            icon.setTint(if (lit) Nihil.VOID else Nihil.INK)
            icon.draw(canvas)
            return
        }
        dots.color = Nihil.INK
        val s = radius * 0.36f
        glyph.reset()
        when (name) {
            "toggle" -> if (playing) {
                canvas.drawRect(x - s * 0.85f, y - s, x - s * 0.25f, y + s, dots)
                canvas.drawRect(x + s * 0.25f, y - s, x + s * 0.85f, y + s, dots)
            } else {
                glyph.moveTo(x - s * 0.7f, y - s)
                glyph.lineTo(x + s, y)
                glyph.lineTo(x - s * 0.7f, y + s)
            }
            "previous" -> {
                canvas.drawRect(x - s, y - s * 0.8f, x - s * 0.7f, y + s * 0.8f, dots)
                glyph.moveTo(x + s * 0.8f, y - s * 0.8f)
                glyph.lineTo(x - s * 0.55f, y)
                glyph.lineTo(x + s * 0.8f, y + s * 0.8f)
            }
            "next" -> {
                canvas.drawRect(x + s * 0.7f, y - s * 0.8f, x + s, y + s * 0.8f, dots)
                glyph.moveTo(x - s * 0.8f, y - s * 0.8f)
                glyph.lineTo(x + s * 0.55f, y)
                glyph.lineTo(x - s * 0.8f, y + s * 0.8f)
            }
        }
        glyph.close()
        canvas.drawPath(glyph, dots)
    }

    private fun pen(typeface: android.graphics.Typeface, textSize: Float, color: Int) {
        type.typeface = typeface
        type.textSize = textSize
        type.color = color
    }

    /** A line centred and cut to fit, with a LED of [led] before it unless that is 0. */
    private fun centred(canvas: Canvas, text: String, typeface: android.graphics.Typeface, textSize: Float, color: Int, room: Float, cx: Float, y: Float, led: Int = 0) {
        pen(typeface, textSize, color)
        val size = min(width, height).toFloat()
        val space = if (led != 0) size * 0.045f else 0f
        val shown = TextUtils.ellipsize(text, type, room - space, TextUtils.TruncateAt.END)
        val left = cx - (type.measureText(shown, 0, shown.length) + space) / 2f
        if (led != 0) {
            dots.color = led
            canvas.drawCircle(left + size * 0.012f, y - textSize * 0.32f, size * 0.012f, dots)
        }
        canvas.drawText(shown, 0, shown.length, left + space, y, type)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pressed = hit(event.x, event.y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (hypot(event.x - downX, event.y - downY) > config.scaledTouchSlop && pressed != null) {
                pressed = null
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val key = pressed
                pressed = null
                invalidate()
                if (key != null && hit(event.x, event.y) == key) press(key)
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = null
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun press(key: String) {
        performClick()
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onKey(key)
    }

    // --- What a screen reader reads ------------------------------------------------------

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = access

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = access.hover(event) || super.dispatchHoverEvent(event)

    /** The computer, what plays, each key and the volume, each a node, read in that order. */
    private inner class Access : Virtual(this@DeckView) {
        override fun items(): List<Int> = ORDER

        override fun bounds(id: Int, out: Rect): Boolean {
            val at = places[id] ?: return false
            at.roundOut(out)
            return true
        }

        override fun describe(id: Int, node: AccessibilityNodeInfo) {
            val res = context
            when (id) {
                NAME -> node.contentDescription = if (answered == false) res.getString(R.string.deck_unreachable, name) else name
                PLAYING -> node.text = message?.takeIf { SystemClock.uptimeMillis() < until }
                    ?: listOfNotNull(title ?: res.getString(R.string.deck_nothing), artist).joinToString(", ")
                VOLUME -> {
                    node.className = "android.widget.SeekBar"
                    node.contentDescription = res.getString(R.string.deck_volume)
                    val now = level
                    when {
                        muted -> node.stateDescription = res.getString(R.string.deck_muted)
                        now != null -> {
                            node.stateDescription = res.getString(R.string.deck_volume_level, now)
                            node.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, now.toFloat())
                        }
                    }
                    node.isScrollable = true
                    node.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
                    node.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
                }
                else -> {
                    val key = KEYS.getOrNull(id - FIRST_KEY) ?: return
                    node.contentDescription = res.getString(label(key))
                    node.className = if (key == "caffeine" || key == "night") "android.widget.Switch" else "android.widget.Button"
                    if (key == "caffeine" || key == "night") {
                        node.isCheckable = true
                        node.isChecked = on[key] == true
                    }
                    node.isClickable = true
                    node.addAction(AccessibilityAction.ACTION_CLICK)
                }
            }
        }

        override fun act(id: Int, action: Int): Boolean {
            if (id == VOLUME) {
                val step = when (action) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
                    else -> return false
                }
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onTurn(step)
                return true
            }
            val key = KEYS.getOrNull(id - FIRST_KEY) ?: return false
            if (action != AccessibilityNodeInfo.ACTION_CLICK) return false
            press(key)
            return true
        }

        override fun at(x: Float, y: Float): Int {
            hit(x, y)?.let { return KEYS.indexOf(it) + FIRST_KEY }
            for (id in intArrayOf(NAME, PLAYING, VOLUME)) if (places[id]?.contains(x, y) == true) return id
            return NONE
        }
    }

    private fun label(key: String): Int = when (key) {
        "previous" -> R.string.deck_previous
        "toggle" -> if (playing) R.string.deck_pause else R.string.deck_play
        "next" -> R.string.deck_next
        "caffeine" -> R.string.deck_caffeine
        "night" -> R.string.deck_night
        else -> R.string.deck_lock
    }

    /**
     * The key a touch is for: each row of keys is a band across the screen, and
     * each key has its share of it, the one in the middle at least 48 dp wide.
     */
    private fun hit(x: Float, y: Float): String? {
        val size = min(width, height).toFloat()
        val dy = (y - height / 2f) / size
        val row = when {
            dy >= MUSIC - 0.135f && dy < MUSIC + 0.115f -> MUSIC_KEYS
            dy >= SWITCHES - 0.105f -> SWITCH_KEYS
            else -> return null
        }
        val at = row.mapNotNull { keys[it] }
        if (at.size != row.size) return null
        val bounds = Fit.cells(FloatArray(at.size) { at[it][0] }, FloatArray(at.size) { at[it][2] }, Nihil.dp(context, 48f))
        return row[Fit.cell(x, bounds)]
    }

    /** The bezel or the crown: the volume, a step at a time, each with a tick. */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val steps = turns.add(-event.getAxisValue(MotionEvent.AXIS_SCROLL)).coerceIn(-1, 1)
            if (steps != 0) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onTurn(steps)
            }
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    companion object {
        private const val STEP = 1f
        private const val SAY = 2500L
        private const val LEDS = Edge.LEDS
        private const val MUSIC = 0.03f
        private const val SWITCHES = 0.32f
        private val MUSIC_KEYS = listOf("previous", "toggle", "next")
        private val SWITCH_KEYS = listOf("caffeine", "night", "lock")
        private val KEYS = MUSIC_KEYS + SWITCH_KEYS
        private const val NAME = 0
        private const val PLAYING = 1
        private const val VOLUME = 2
        private const val FIRST_KEY = 3
        private val ORDER = listOf(NAME, PLAYING, FIRST_KEY, FIRST_KEY + 1, FIRST_KEY + 2, VOLUME, FIRST_KEY + 3, FIRST_KEY + 4, FIRST_KEY + 5)
        private const val DASH = "—"
    }
}

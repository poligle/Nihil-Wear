package com.nihilshell.wear.ui

import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/**
 * What a view draws on its canvas, as nodes a screen reader reaches: one for
 * each thing in it, with where it is, what it says and what it does. With the
 * framework's own provider, as AndroidX's helper would.
 */
abstract class Virtual(private val host: View) : AccessibilityNodeProvider() {
    private val manager = host.context.getSystemService(AccessibilityManager::class.java)
    private val rect = Rect()
    private val where = IntArray(2)
    private var focused = NONE
    private var hovered = NONE

    /** Its things, in the order they are read. */
    abstract fun items(): List<Int>

    /** Where [id] is, in the view: false when it isn't on the screen. */
    abstract fun bounds(id: Int, out: Rect): Boolean

    /** What [id] says and what it does. */
    abstract fun describe(id: Int, node: AccessibilityNodeInfo)

    /** [action] on [id]: whether it was done. */
    abstract fun act(id: Int, action: Int): Boolean

    /** What is under a finger at [x], [y], or [NONE]. */
    abstract fun at(x: Float, y: Float): Int

    /** [id] has the screen reader's focus. */
    open fun focused(id: Int) {}

    override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo {
        if (id == HOST_VIEW_ID) {
            val node = AccessibilityNodeInfo(host)
            host.onInitializeAccessibilityNodeInfo(node)
            for (item in items()) node.addChild(host, item)
            return node
        }
        val node = AccessibilityNodeInfo(host, id)
        node.packageName = host.context.packageName
        node.className = View::class.java.name
        node.setParent(host)
        node.isEnabled = true
        node.isVisibleToUser = bounds(id, rect) && host.isShown
        host.getLocationOnScreen(where)
        rect.offset(where[0], where[1])
        node.setBoundsInScreen(rect)
        if (focused == id) {
            node.isAccessibilityFocused = true
            node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        } else {
            node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
        }
        describe(id, node)
        return node
    }

    override fun performAction(id: Int, action: Int, arguments: Bundle?): Boolean {
        if (id == HOST_VIEW_ID) return host.performAccessibilityAction(action, arguments)
        return when (action) {
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                if (focused == id) return false
                val before = focused
                focused = id
                if (before != NONE) send(before, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                host.invalidate()
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                focused(id)
                true
            }
            AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                if (focused != id) return false
                focused = NONE
                host.invalidate()
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                true
            }
            else -> act(id, action).also { done ->
                if (done && action == AccessibilityNodeInfo.ACTION_CLICK) send(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
            }
        }
    }

    /** Exploring by touch: call from the view's dispatchHoverEvent. */
    fun hover(event: MotionEvent): Boolean {
        if (manager == null || !manager.isEnabled || !manager.isTouchExplorationEnabled) return false
        return when (event.action) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val id = at(event.x, event.y)
                hovered(id)
                id != NONE
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                hovered(NONE)
                true
            }
            else -> false
        }
    }

    private fun hovered(id: Int) {
        if (id == hovered) return
        val before = hovered
        hovered = id
        if (id != NONE) send(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
        if (before != NONE) send(before, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
    }

    /** What it shows changed: the screen reader reads its nodes again. */
    fun changed() {
        if (manager == null || !manager.isEnabled) return
        val parent = host.parent ?: return
        val event = AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        event.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE
        host.onInitializeAccessibilityEvent(event)
        parent.requestSendAccessibilityEvent(host, event)
    }

    /** What [id] says of itself changed: a screen reader on it says it again. */
    fun changed(id: Int) {
        if (manager == null || !manager.isEnabled) return
        val parent = host.parent ?: return
        val event = AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        event.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION
        event.packageName = host.context.packageName
        event.setSource(host, id)
        parent.requestSendAccessibilityEvent(host, event)
    }

    private fun send(id: Int, type: Int) {
        if (manager == null || !manager.isEnabled) return
        val parent = host.parent ?: return
        val node = createAccessibilityNodeInfo(id)
        val event = AccessibilityEvent(type)
        event.packageName = host.context.packageName
        event.className = node.className
        event.contentDescription = node.contentDescription
        node.text?.let { event.text.add(it) }
        event.isEnabled = true
        event.setSource(host, id)
        parent.requestSendAccessibilityEvent(host, event)
    }

    companion object {
        const val NONE = Int.MIN_VALUE
    }
}

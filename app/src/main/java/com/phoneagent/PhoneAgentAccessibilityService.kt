package com.phoneagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class PhoneAgentAccessibilityService : AccessibilityService() {

    companion object {
        var instance: PhoneAgentAccessibilityService? = null
    }

    data class ScreenItem(val id: Int, val label: String, val bounds: Rect, val node: AccessibilityNodeInfo)
    val lastScreenItems = mutableListOf<ScreenItem>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance == this) instance = null
    }

    fun dumpScreen(): String {
        val root = rootInActiveWindow ?: return "No active screen found."
        lastScreenItems.clear()
        val sb = StringBuilder()
        var id = 1

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val label = when {
                text.isNotEmpty() -> text
                desc.isNotEmpty() -> desc
                else -> ""
            }
            if (label.isNotEmpty() && (node.isClickable || node.isEditable || node.isVisibleToUser)) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) {
                    val tag = if (node.isEditable) "[INPUT]" else if (node.isClickable) "[BTN]" else "[TXT]"
                    lastScreenItems.add(ScreenItem(id, label, r, node))
                    sb.append("[$id] $tag $label (${r.centerX()},${r.centerY()})\n")
                    id++
                }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }

        walk(root)
        return if (sb.isEmpty()) "Screen has no readable elements." else sb.toString()
    }

    fun clickById(id: Int): Boolean {
        val item = lastScreenItems.find { it.id == id } ?: return false
        if (item.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        return tapCoordinates(item.bounds.centerX().toFloat(), item.bounds.centerY().toFloat())
    }

    fun typeById(id: Int, text: String): Boolean {
        val item = lastScreenItems.find { it.id == id } ?: return false
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return item.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun tapCoordinates(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun scroll(down: Boolean): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val startY = if (down) metrics.heightPixels * 0.75f else metrics.heightPixels * 0.25f
        val endY = if (down) metrics.heightPixels * 0.25f else metrics.heightPixels * 0.75f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
}
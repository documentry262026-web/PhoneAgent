package com.phoneagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class PhoneAgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PhoneAgentAccessibilityService? = null

        // When true, the service watches the screen for a Send button and taps it once.
        @Volatile
        var autoSendPending: Boolean = false

        @Volatile
        var autoSendTargetPackage: String = ""

        @Volatile
        var autoSendExpiresAt: Long = 0L

        fun armAutoSend(targetPackage: String, timeoutMs: Long = 12000L) {
            autoSendTargetPackage = targetPackage
            autoSendExpiresAt = System.currentTimeMillis() + timeoutMs
            autoSendPending = true
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!autoSendPending) return
        if (System.currentTimeMillis() > autoSendExpiresAt) {
            autoSendPending = false
            return
        }

        val pkg = event?.packageName?.toString().orEmpty()
        if (autoSendTargetPackage.isNotEmpty() && pkg != autoSendTargetPackage) {
            return
        }

        // Wait briefly so WhatsApp / target app finishes rendering the pre-filled chat
        handler.postDelayed({
            if (autoSendPending && System.currentTimeMillis() <= autoSendExpiresAt) {
                if (tryClickSendButton()) {
                    autoSendPending = false
                }
            }
        }, 700L)
    }

    override fun onInterrupt() {}

    private fun tryClickSendButton(): Boolean {
        val root = rootInActiveWindow ?: return false
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        collectNodes(root, allNodes)

        // Match WhatsApp & common messaging app Send buttons by view ID, content description, or text
        val sendNode = allNodes.firstOrNull { node ->
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val txt = node.text?.toString()?.trim()?.lowercase().orEmpty()

            val looksLikeSend = id.endsWith(":id/send") ||
                    desc == "send" ||
                    txt == "send" ||
                    desc.contains("send message")

            looksLikeSend && node.isVisibleToUser && node.isEnabled
        } ?: return false

        // 1. Try direct accessibility click
        if (sendNode.isClickable && sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }

        // 2. Fallback: tap the parent container if clickable
        val parent = sendNode.parent
        if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }

        // 3. Final fallback: physical gesture tap at the center of the button
        val rect = Rect()
        sendNode.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            return tap(rect.centerX().toFloat(), rect.centerY().toFloat())
        }
        return false
    }

    fun dumpScreen(): String {
        val root = rootInActiveWindow ?: return "No active screen found."
        val lines = mutableListOf<String>()
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        collectNodes(root, allNodes)
        allNodes.forEach { node ->
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            val label = when {
                t.isNotEmpty() -> t
                d.isNotEmpty() -> d
                else -> ""
            }
            if (label.isNotEmpty()) lines.add(label)
        }
        return if (lines.isEmpty()) "Screen has no readable text." else lines.take(40).joinToString("\n")
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (node == null) return
        out.add(node)
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), out)
        }
    }

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 100)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 300): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }
}
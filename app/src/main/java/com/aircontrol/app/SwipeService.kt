package com.aircontrol.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class SwipeService : AccessibilityService() {
    companion object { var inst: SwipeService? = null }

    override fun onServiceConnected() { inst = this }
    override fun onUnbind(intent: Intent?): Boolean { inst = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun swipe(fromY: Float, toY: Float) {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val p = Path()
        p.moveTo(x, m.heightPixels * fromY)
        p.lineTo(x, m.heightPixels * toY)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 250)).build()
        dispatchGesture(g, null, null)
    }

    fun swipeUp() = swipe(0.75f, 0.25f)
    fun swipeDown() = swipe(0.25f, 0.75f)

    fun tap(x: Float, y: Float) {
        val p = Path()
        p.moveTo(x, y)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build()
        dispatchGesture(g, null, null)
    }

    fun back() { performGlobalAction(GLOBAL_ACTION_BACK) }
    fun home() { performGlobalAction(GLOBAL_ACTION_HOME) }
}

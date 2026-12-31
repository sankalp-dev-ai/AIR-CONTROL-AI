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

    fun swipeUp() {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val p = Path()
        p.moveTo(x, m.heightPixels * 0.75f)
        p.lineTo(x, m.heightPixels * 0.25f)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 250)).build()
        dispatchGesture(g, null, null)
    }
}

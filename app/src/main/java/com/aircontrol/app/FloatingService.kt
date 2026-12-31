package com.aircontrol.app

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var dot: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val v = TextView(this)
        v.text = "🤖"
        v.textSize = 36f
        v.alpha = if (HandService.running) 1f else 0.4f
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = 50
        lp.y = 300
        var sx = 0f
        var sy = 0f
        var ox = 0
        var oy = 0
        var moved = false
        var downTime = 0L
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y
                    moved = false
                    downTime = SystemClock.uptimeMillis()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt()
                    val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    lp.x = ox + dx
                    lp.y = oy + dy
                    wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (SystemClock.uptimeMillis() - downTime > 700) {
                            stopService(Intent(this, HandService::class.java))
                            stopSelf()
                        } else if (HandService.running) {
                            stopService(Intent(this, HandService::class.java))
                            v.alpha = 0.4f
                        } else {
                            startForegroundService(Intent(this, HandService::class.java))
                            v.alpha = 1f
                        }
                    }
                }
            }
            true
        }
        wm.addView(v, lp)
        dot = v
    }

    override fun onDestroy() {
        dot?.let { wm.removeView(it) }
        super.onDestroy()
    }
}

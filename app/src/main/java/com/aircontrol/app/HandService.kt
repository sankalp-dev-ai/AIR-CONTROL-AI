package com.aircontrol.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors
import kotlin.math.hypot

class HandService : LifecycleService() {
    companion object { var running = false }

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var landmarker: HandLandmarker? = null
    private lateinit var wm: WindowManager
    private var dot: View? = null
    private var dotLp: WindowManager.LayoutParams? = null
    private var dotBg: GradientDrawable? = null

    private var lastRun = 0L
    private var lastFire = 0L
    private var lastDir = 0
    private var lastAction = 0L
    private var lastTap = 0L
    private var holdId = 0
    private var holdStart = 0L
    private var fireDone = false
    private var pointerMode = false
    private var wasPinch = false
    private var sw = 0f
    private var sh = 0f
    private var px = 0f
    private var py = 0f
    private val hist = ArrayList<Pair<Long, Float>>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        running = true
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("hand", "Hand control", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "hand")
            .setContentTitle("AirControl AI")
            .setContentText("Camera is on for hand control")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(1, n)
        }
        if (landmarker == null) {
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(1)
                .build()
            landmarker = HandLandmarker.createFromOptions(this, opts)
            val m = resources.displayMetrics
            sw = m.widthPixels.toFloat()
            sh = m.heightPixels.toFloat()
            px = sw / 2f
            py = sh / 2f
            createDot()
            startCamera()
        }
        return START_NOT_STICKY
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun createDot() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            val v = View(this)
            val bg = GradientDrawable()
            bg.shape = GradientDrawable.OVAL
            bg.setColor(Color.parseColor("#2979FF"))
            bg.setStroke(4, Color.WHITE)
            v.background = bg
            val lp = WindowManager.LayoutParams(
                70, 70,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            v.visibility = View.GONE
            wm.addView(v, lp)
            dot = v
            dotLp = lp
            dotBg = bg
        } catch (e: Exception) {
        }
    }

    private fun setMode(on: Boolean) {
        pointerMode = on
        wasPinch = false
        hist.clear()
        main.post { dot?.visibility = if (on) View.VISIBLE else View.GONE }
        toast(if (on) "पॉइंटर मोड" else "स्क्रॉल मोड")
    }

    private fun moveDot(x: Float, y: Float) {
        main.post {
            val v = dot
            val lp = dotLp
            if (v != null && lp != null) {
                lp.x = (x - 35f).toInt()
                lp.y = (y - 35f).toInt()
                try { wm.updateViewLayout(v, lp) } catch (e: Exception) {}
            }
        }
    }

    private fun flash() {
        main.post {
            dotBg?.setColor(Color.RED)
            main.postDelayed({ dotBg?.setColor(Color.parseColor("#2979FF")) }, 250)
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(android.util.Size(480, 640))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(executor) { proxy -> analyze(proxy) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun dist(a: NormalizedLandmark, b: NormalizedLandmark): Float {
        return hypot(a.x() - b.x(), a.y() - b.y())
    }

    private fun resetAll() {
        hist.clear()
        holdId = 0
        fireDone = false
        wasPinch = false
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            val now = SystemClock.uptimeMillis()
            if (now - lastRun < 50) return
            lastRun = now
            val raw = proxy.toBitmap()
            val m = Matrix()
            m.postRotate(proxy.imageInfo.rotationDegrees.toFloat())
            val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            val result = landmarker?.detectForVideo(BitmapImageBuilder(bmp).build(), now)
            val hands = result?.landmarks()
            if (hands == null || hands.isEmpty()) {
                resetAll()
                return
            }
            val l = hands[0]
            val i = dist(l[8], l[0]) > dist(l[6], l[0]) * 1.15f
            val mid = dist(l[12], l[0]) > dist(l[10], l[0]) * 1.15f
            val r = dist(l[16], l[0]) > dist(l[14], l[0]) * 1.15f
            val p = dist(l[20], l[0]) > dist(l[18], l[0]) * 1.15f
            val size = dist(l[0], l[9])
            val pinch = dist(l[4], l[8]) < 0.3f * size
            val id = classify(l, i, mid, r, p, pinch)

            holdGesture(id, now)
            if (!pointerMode && id == 1) palmMotion(l[9].y(), now) else if (pointerMode || id != 0) hist.clear()
            if (pointerMode) pointer(l, id, size, pinch, now)
        } catch (e: Exception) {
        } finally {
            proxy.close()
        }
    }

    // 0 none, 1 palm, 2 three fingers, 3 fist, 4 thumb down, 5 rock
    private fun classify(l: List<NormalizedLandmark>, i: Boolean, mid: Boolean, r: Boolean, p: Boolean, pinch: Boolean): Int {
        if (i && mid && r && p) return 1
        if (i && mid && r && !p) return 2
        if (i && p && !mid && !r) return 5
        if (!i && !mid && !r && !p && !(pinch && dist(l[8], l[0]) > dist(l[0], l[9]) * 1.1f)) {
            return if (l[4].y() - l[2].y() > 0.4f * dist(l[0], l[9])) 4 else 3
        }
        return 0
    }

    private fun holdGesture(id: Int, now: Long) {
        if (id != holdId) {
            holdId = id
            holdStart = now
            fireDone = false
            return
        }
        if (id == 0 || id == 1 || fireDone) return
        val need = if (id == 2) 500 else 1000
        if (now - holdStart >= need && now - lastAction > 1500) {
            fireDone = true
            lastAction = now
            when (id) {
                2 -> { SwipeService.inst?.tap(sw / 2f, sh / 2f); toast("पॉज़ / प्ले") }
                3 -> setMode(!pointerMode)
                4 -> { SwipeService.inst?.back(); toast("बैक") }
                5 -> { SwipeService.inst?.home(); toast("होम") }
            }
        }
    }

    private fun palmMotion(y: Float, now: Long) {
        hist.add(Pair(now, y))
        while (hist.size > 0 && now - hist[0].first > 600) hist.removeAt(0)
        if (hist.size < 2) return
        if (now - lastFire < 1200) return
        val d = y - hist[0].second
        if (d < -0.12f && (lastDir != 1 || now - lastFire > 2000)) {
            lastDir = -1
            lastFire = now
            hist.clear()
            SwipeService.inst?.swipeUp()
            toast("ऊपर")
        } else if (d > 0.12f && (lastDir != -1 || now - lastFire > 2000)) {
            lastDir = 1
            lastFire = now
            hist.clear()
            SwipeService.inst?.swipeDown()
            toast("नीचे")
        }
    }

    private fun pointer(l: List<NormalizedLandmark>, id: Int, size: Float, pinch: Boolean, now: Long) {
        if (id != 0) return
        if (pinch) {
            if (!wasPinch && now - lastTap > 600) {
                lastTap = now
                SwipeService.inst?.tap(px, py)
                flash()
            }
            wasPinch = true
            return
        }
        wasPinch = false
        val nx = ((1f - l[8].x()) - 0.1f) / 0.8f
        val ny = (l[8].y() - 0.1f) / 0.8f
        val tx = nx.coerceIn(0f, 1f) * sw
        val ty = ny.coerceIn(0f, 1f) * sh
        val d = hypot(tx - px, ty - py)
        if (d < 8f) return
        val a = (d / (0.25f * sw)).coerceIn(0.15f, 0.9f)
        px += (tx - px) * a
        py += (ty - py) * a
        moveDot(px, py)
    }

    override fun onDestroy() {
        running = false
        val v = dot
        if (v != null) {
            try { wm.removeView(v) } catch (e: Exception) {}
        }
        dot = null
        landmarker?.close()
        landmarker = null
        executor.shutdown()
        super.onDestroy()
    }
}

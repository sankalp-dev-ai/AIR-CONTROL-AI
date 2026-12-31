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
    private var lastToggle = 0L
    private var lastTap = 0L
    private var palmStart = 0L
    private var seen = 0
    private var lastGesture = 0
    private var pointerMode = false
    private var wasPinch = false
    private var sw = 0f
    private var sh = 0f
    private var px = 0f
    private var py = 0f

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

    private fun createDot() {
        try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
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
        seen = 0
        lastGesture = 0
        wasPinch = false
        main.post { dot?.visibility = if (on) View.VISIBLE else View.GONE }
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

    private fun analyze(proxy: ImageProxy) {
        try {
            val now = SystemClock.uptimeMillis()
            val gap = if (pointerMode) 40 else 100
            if (now - lastRun < gap) return
            lastRun = now
            val raw = proxy.toBitmap()
            val m = Matrix()
            m.postRotate(proxy.imageInfo.rotationDegrees.toFloat())
            val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            val result = landmarker?.detectForVideo(BitmapImageBuilder(bmp).build(), now)
            val hands = result?.landmarks()
            if (hands == null || hands.isEmpty()) {
                seen = 0
                lastGesture = 0
                palmStart = 0
                wasPinch = false
                return
            }
            val l = hands[0]
            val i = l[8].y() < l[6].y()
            val mid = l[12].y() < l[10].y()
            val r = l[16].y() < l[14].y()
            val p = l[20].y() < l[18].y()
            val palm = i && mid && r && p

            if (palm) {
                if (palmStart == 0L) palmStart = now
                if (now - palmStart > 1000 && now - lastToggle > 2000) {
                    lastToggle = now
                    palmStart = 0
                    setMode(!pointerMode)
                    return
                }
            } else {
                palmStart = 0
            }

            if (pointerMode) pointer(l, palm, now) else scroll(i, mid, r, p, now)
        } catch (e: Exception) {
        } finally {
            proxy.close()
        }
    }

    private fun pointer(l: List<NormalizedLandmark>, palm: Boolean, now: Long) {
        if (palm) return
        val size = dist(l[0], l[9])
        val pinch = dist(l[4], l[8]) < 0.3f * size
        if (pinch) {
            if (!wasPinch && now - lastTap > 800) {
                lastTap = now
                SwipeService.inst?.tap(px, py)
                flash()
            }
            wasPinch = true
            return
        }
        wasPinch = false
        val nx = ((1f - l[8].x()) - 0.2f) / 0.6f
        val ny = (l[8].y() - 0.15f) / 0.6f
        val tx = nx.coerceIn(0f, 1f) * sw
        val ty = ny.coerceIn(0f, 1f) * sh
        px += (tx - px) * 0.4f
        py += (ty - py) * 0.4f
        moveDot(px, py)
    }

    private fun scroll(i: Boolean, mid: Boolean, r: Boolean, p: Boolean, now: Long) {
        var g = 0
        if (i && !mid && !r && !p) g = 1
        else if (i && mid && !r && !p) g = 2
        handle(g, now)
    }

    private fun handle(g: Int, now: Long) {
        if (g == 0) { seen = 0; lastGesture = 0; return }
        if (g == lastGesture) seen++ else { seen = 1; lastGesture = g }
        if (seen >= 3 && now - lastFire > 1500) {
            lastFire = now
            seen = 0
            if (g == 1) SwipeService.inst?.swipeUp()
            if (g == 2) SwipeService.inst?.swipeDown()
        }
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

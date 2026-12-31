package com.aircontrol.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors
import kotlin.math.hypot

class HandService : LifecycleService() {
    private val executor = Executors.newSingleThreadExecutor()
    private var landmarker: HandLandmarker? = null
    private var lastRun = 0L
    private var lastFire = 0L
    private var seen = 0
    private var lastGesture = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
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
            startCamera()
        }
        return START_NOT_STICKY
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

    private fun analyze(proxy: ImageProxy) {
        try {
            val now = SystemClock.uptimeMillis()
            if (now - lastRun < 100) return
            lastRun = now
            val raw = proxy.toBitmap()
            val m = Matrix()
            m.postRotate(proxy.imageInfo.rotationDegrees.toFloat())
            val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            val result = landmarker?.detectForVideo(BitmapImageBuilder(bmp).build(), now)
            val hands = result?.landmarks()
            var g = 0
            if (hands != null && hands.isNotEmpty()) {
                val l = hands[0]
                val i = l[8].y() < l[6].y()
                val mid = l[12].y() < l[10].y()
                val r = l[16].y() < l[14].y()
                val p = l[20].y() < l[18].y()
                if (i && !mid && !r && !p) g = 1
                else if (i && mid && !r && !p) g = 2
            }
            handle(g, now)
        } catch (e: Exception) {
        } finally {
            proxy.close()
        }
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
        landmarker?.close()
        landmarker = null
        executor.shutdown()
        super.onDestroy()
    }
}

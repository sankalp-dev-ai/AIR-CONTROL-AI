package com.aircontrol.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(40, 80, 40, 40)

        fun add(label: String, action: () -> Unit) {
            val b = Button(this)
            b.text = label
            b.setOnClickListener { action() }
            box.addView(b)
        }

        add("1. Overlay permission") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        add("2. Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        add("3. Camera + notification permission") {
            requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        add("4. Start dot") { startService(Intent(this, FloatingService::class.java)) }
        add("5. Start hand control") { startForegroundService(Intent(this, HandService::class.java)) }
        add("Stop hand control") { stopService(Intent(this, HandService::class.java)) }
        add("Stop dot") { stopService(Intent(this, FloatingService::class.java)) }
        setContentView(box)
    }
}

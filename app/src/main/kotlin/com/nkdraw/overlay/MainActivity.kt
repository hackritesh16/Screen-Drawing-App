package com.nkdraw.overlay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private var waitingForPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            setBackgroundColor(0xFF080A12.toInt())
        }
        val title = TextView(this).apply {
            text = "NK DRAW"
            textSize = 32f
            setTextColor(0xFF00E5FF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "DRAW OVER ANY APP"
            textSize = 13f
            setLetterSpacing(0.16f)
            setTextColor(0xFF9B5CFF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 28)
        }
        val start = Button(this).apply {
            text = "START DRAWING"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    waitingForPermission = true
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                } else {
                    launchOverlay()
                }
            }
        }
        val note = TextView(this).apply {
            text = "Allow “Display over other apps” permission. Tap DRAW to sketch on the screen. Tap LOCK to let game touches pass through. Use CLOSE to stop the overlay."
            textSize = 13f
            setTextColor(0xFF8994AA.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        }
        root.addView(title)
        root.addView(subtitle)
        root.addView(start)
        root.addView(note)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (waitingForPermission && Settings.canDrawOverlays(this)) {
            waitingForPermission = false
            launchOverlay()
        }
    }

    private fun launchOverlay() {
        val intent = Intent(this, OverlayService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        finish()
    }
}

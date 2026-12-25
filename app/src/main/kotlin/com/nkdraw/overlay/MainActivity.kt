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
            textSize = 30f
            setTextColor(0xFF00E5FF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Floating screen drawing tools"
            textSize = 15f
            setTextColor(0xFFB7C2D8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 28)
        }
        val start = Button(this).apply {
            text = "Enable drawing overlay"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                } else {
                    startService(Intent(this@MainActivity, OverlayService::class.java))
                    finish()
                }
            }
        }
        val note = TextView(this).apply {
            text = "Allow “Display over other apps” permission. In drawing mode, touch input is used for drawing; lock the canvas to interact with your game again."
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
        if (Settings.canDrawOverlays(this) && intent.getBooleanExtra("resume_overlay", false)) {
            startService(Intent(this, OverlayService::class.java))
            finish()
        }
    }
}

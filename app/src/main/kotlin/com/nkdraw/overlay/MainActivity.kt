package com.nkdraw.overlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER
        root.setPadding(dp(28), dp(32), dp(28), dp(32))
        root.setBackgroundColor(Neon.BG)

        root.addView(label("NK DRAW", 36f, Neon.CYAN))
        val subtitle = label("DRAW OVER ANY APP", 13f, Neon.PURPLE)
        subtitle.letterSpacing = 0.16f
        root.addView(subtitle)

        val start = label("START DRAWING", 16f, Neon.TEXT)
        start.background = rounded(Neon.CHIP, 14, Neon.CYAN)
        start.setPadding(dp(16), dp(16), dp(16), dp(16))
        start.setOnClickListener { startDrawing() }
        val params = LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT)
        params.setMargins(0, dp(32), 0, dp(24))
        root.addView(start, params)

        root.addView(label(
            "Allow Display over other apps. LOCKED mode passes touches to the app below. Tap \u2715 to close.",
            13f, Neon.MUTED
        ))
        setContentView(root)
    }

    private fun label(value: String, size: Float, color: Int): TextView {
        val view = TextView(this)
        view.text = value
        view.textSize = size
        view.setTextColor(color)
        view.gravity = Gravity.CENTER
        return view
    }

    private fun startDrawing() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else {
            launchOverlay()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // The overlay works even if notifications are denied.
        if (requestCode == 1 && grantResults.isNotEmpty()) launchOverlay()
    }

    private fun launchOverlay() {
        startForegroundService(Intent(this, OverlayService::class.java))
        finish()
    }
}

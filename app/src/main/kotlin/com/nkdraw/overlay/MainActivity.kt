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
    private var previewSoundEngine: SoundEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        previewSoundEngine = SoundEngine(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(32), dp(28), dp(32))
            setBackgroundColor(Neon.BG)
        }

        root.addView(label("NK DRAW", 36f, Neon.CYAN))
        val subtitle = label("LINES \u2022 CIRCLES \u2022 SOUND", 13f, Neon.PURPLE).apply {
            letterSpacing = 0.14f
        }
        root.addView(subtitle)

        val start = label("START OVERLAY", 16f, Neon.TEXT).apply {
            background = rounded(Neon.CHIP, 14, Neon.CYAN, strokeDp = 2)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnClickListener { startDrawing() }
        }
        val startParams = LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(28), 0, dp(22))
        }
        root.addView(start, startParams)

        root.addView(label("TEST SOUNDS", 11f, Neon.MUTED).apply {
            letterSpacing = 0.12f
        })
        val soundTestRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(
            SoundType.LONG to Neon.CYAN,
            SoundType.MEDIUM to Neon.PURPLE,
            SoundType.SHORT to Neon.GOLD
        ).forEach { (sound, color) ->
            val btn = label(sound.label, 13f, color).apply {
                background = rounded(Neon.CHIP, 10, color)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener { previewSoundEngine?.play(sound) }
            }
            val p = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), dp(8), dp(4), dp(20))
            }
            soundTestRow.addView(btn, p)
        }
        root.addView(soundTestRow, LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT))

        root.addView(label(
            "EDIT: Draw Line/Circle, move & resize, tap 3 Lines preset, and assign Long / Medium / Short.\n\n" +
                "PLAY: Full screen drag/swipe across lines to hear sound.\n\n" +
                "PASS: Rest of screen goes straight to the game; direct taps on lines/circles play sound.\n\n" +
                "LOCK: Passes all touches straight through to the app below.",
            13f, Neon.MUTED
        ))

        setContentView(root)
    }

    private fun label(value: String, size: Float, color: Int): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
        }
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

    override fun onDestroy() {
        previewSoundEngine?.release()
        previewSoundEngine = null
        super.onDestroy()
    }
}

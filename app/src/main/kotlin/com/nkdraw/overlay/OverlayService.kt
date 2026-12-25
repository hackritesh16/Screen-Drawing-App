package com.nkdraw.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.abs

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var canvasView: DrawingView
    private lateinit var canvasParams: WindowManager.LayoutParams
    private lateinit var root: LinearLayout
    private lateinit var rootParams: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var bubble: TextView
    private lateinit var modeButton: TextView
    private val toolButtons = LinkedHashMap<Tool, TextView>()
    private val colorDots = LinkedHashMap<Int, View>()
    private var drawing = false

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        canvasView = DrawingView(this)
        canvasParams = overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        applyTouchMode()
        wm.addView(canvasView, canvasParams)

        buildToolbar()
        rootParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        rootParams.x = dp(8)
        rootParams.y = dp(48)
        wm.addView(root, rootParams)
        selectTool(Tool.PEN)
        selectColor(Neon.CYAN)
        setDrawing(false)
    }

    private fun overlayParams(w: Int, h: Int): WindowManager.LayoutParams {
        val params = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        return params
    }

    private fun startAsForeground() {
        val channelId = "nk_draw_overlay"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(channelId, "NK DRAW overlay", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("NK DRAW is active")
            .setContentText("Drawing toolbar is on screen. Tap STOP to close.")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "STOP", stop)
            .build()
        startForeground(42, notification)
    }

    private fun buildToolbar() {
        root = LinearLayout(this)
        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(8), dp(6), dp(8), dp(8))
        panel.background = rounded(Neon.PANEL, 16, Neon.PURPLE)

        val title = chip("NK DRAW") {}
        title.setTextColor(Neon.CYAN)
        makeDraggable(title) {}
        panel.addView(row(listOf(title, chip("\u2014") { setMinimized(true) }, chip("\u2715") { stopSelf() })))

        modeButton = chip("") { setDrawing(!drawing) }
        panel.addView(row(listOf(modeButton)))

        Tool.values().forEach { t -> toolButtons[t] = chip(t.label) { selectTool(t) } }
        val hide = chip("Hide") {}
        hide.setOnClickListener {
            val show = canvasView.visibility != View.VISIBLE
            if (!show) setDrawing(false)
            canvasView.visibility = if (show) View.VISIBLE else View.INVISIBLE
            hide.text = if (show) "Hide" else "Show"
        }
        val tools = toolButtons.values.toList()
        panel.addView(row(tools.take(4)))
        panel.addView(row(tools.drop(4) + hide))

        val colors = listOf(Neon.CYAN, Neon.PURPLE, 0xFFFF3D71.toInt(), 0xFFFFD54F.toInt(), 0xFF39FF88.toInt(), 0xFFFFFFFF.toInt())
        colors.forEach { c ->
            val dot = View(this)
            dot.setOnClickListener { selectColor(c) }
            colorDots[c] = dot
        }
        panel.addView(row(colorDots.values.toList()))

        val size = SeekBar(this)
        size.max = 14
        size.progress = 3
        size.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                canvasView.brushWidth = dp(progress + 1).toFloat()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(size, LinearLayout.LayoutParams(dp(264), dp(32)))

        panel.addView(row(listOf(
            chip("Undo") { canvasView.undo() },
            chip("Redo") { canvasView.redo() },
            chip("Clear") { canvasView.clear() }
        )))

        bubble = TextView(this)
        bubble.text = "NK"
        bubble.textSize = 15f
        bubble.gravity = Gravity.CENTER
        bubble.setTextColor(Neon.CYAN)
        bubble.background = rounded(Neon.PANEL, 26, Neon.CYAN)
        bubble.visibility = View.GONE
        makeDraggable(bubble) { setMinimized(false) }

        root.addView(panel)
        root.addView(bubble, LinearLayout.LayoutParams(dp(52), dp(52)))
    }

    private fun row(views: List<View>): LinearLayout {
        val line = LinearLayout(this)
        line.orientation = LinearLayout.HORIZONTAL
        line.layoutParams = LinearLayout.LayoutParams(dp(264), dp(36))
        views.forEach { view ->
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            params.setMargins(dp(2), dp(2), dp(2), dp(2))
            line.addView(view, params)
        }
        return line
    }

    private fun chip(label: String, action: () -> Unit): TextView {
        val view = TextView(this)
        view.text = label
        view.textSize = 12f
        view.gravity = Gravity.CENTER
        view.setTextColor(Neon.TEXT)
        view.background = rounded(Neon.CHIP, 8)
        view.setOnClickListener { action() }
        return view
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(handle: View, onTap: () -> Unit) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = rootParams.x
                    startY = rootParams.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) moveToolbar(startX + dx.toInt(), startY + dy.toInt())
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap()
                }
            }
            true
        }
    }

    private fun moveToolbar(x: Int, y: Int) {
        val screen = resources.displayMetrics
        rootParams.x = x.coerceIn(0, (screen.widthPixels - root.width).coerceAtLeast(0))
        rootParams.y = y.coerceIn(0, (screen.heightPixels - root.height).coerceAtLeast(0))
        wm.updateViewLayout(root, rootParams)
    }

    private fun setMinimized(minimized: Boolean) {
        panel.visibility = if (minimized) View.GONE else View.VISIBLE
        bubble.visibility = if (minimized) View.VISIBLE else View.GONE
        if (minimized) setDrawing(false)
        root.post { moveToolbar(rootParams.x, rootParams.y) }
    }

    private fun selectTool(tool: Tool) {
        canvasView.tool = tool
        toolButtons.forEach { entry ->
            entry.value.background = rounded(Neon.CHIP, 8, if (entry.key == tool) Neon.CYAN else 0)
        }
    }

    private fun selectColor(color: Int) {
        canvasView.color = color
        colorDots.forEach { entry ->
            entry.value.background = rounded(entry.key, 18)
            entry.value.alpha = if (entry.key == color) 1f else 0.4f
        }
    }

    private fun setDrawing(enabled: Boolean) {
        drawing = enabled
        if (enabled) canvasView.visibility = View.VISIBLE
        modeButton.text = if (enabled) "DRAW ON  \u2022  tap to LOCK" else "LOCKED  \u2022  tap to DRAW"
        modeButton.background = rounded(Neon.CHIP, 8, if (enabled) Neon.CYAN else Neon.PURPLE)
        applyTouchMode()
        wm.updateViewLayout(canvasView, canvasParams)
    }

    private fun applyTouchMode() {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        canvasParams.flags = if (drawing) base else base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        // Android 12+ blocks touches through an opaque overlay, so lower its opacity when locked.
        canvasParams.alpha = if (!drawing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.INPUT_SERVICE) as InputManager).maximumObscuringOpacityForTouch
        } else {
            1f
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        root.post { moveToolbar(rootParams.x, rootParams.y) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (::canvasView.isInitialized && canvasView.isAttachedToWindow) wm.removeView(canvasView)
        if (::root.isInitialized && root.isAttachedToWindow) wm.removeView(root)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val ACTION_STOP = "com.nkdraw.overlay.STOP"
    }
}

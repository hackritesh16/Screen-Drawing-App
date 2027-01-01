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
    private lateinit var soundEngine: SoundEngine
    private lateinit var canvasView: DrawingView
    private lateinit var canvasParams: WindowManager.LayoutParams
    private lateinit var root: LinearLayout
    private lateinit var rootParams: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var bubble: TextView

    private lateinit var editControls: LinearLayout
    private lateinit var playHintBar: TextView
    private lateinit var selectedLabel: TextView
    private lateinit var soundRow: LinearLayout
    private lateinit var styleRow: LinearLayout
    private lateinit var widthBar: SeekBar
    private lateinit var hideButton: TextView
    private lateinit var labelsButton: TextView
    private lateinit var undoButton: TextView
    private lateinit var redoButton: TextView
    private lateinit var clearButton: TextView

    private val modeButtons = LinkedHashMap<OverlayMode, TextView>()
    private val toolButtons = LinkedHashMap<Tool, TextView>()
    private val soundButtons = LinkedHashMap<SoundType, TextView>()
    private val colorDots = LinkedHashMap<Int, View>()

    private var mode = OverlayMode.EDIT
    private var updatingWidthBar = false
    private var widthDragStart: Pair<List<ShapeItem>, Int>? = null

    private val palette = listOf(Neon.CYAN, Neon.PURPLE, Neon.GOLD, Neon.GREEN, Neon.ROSE)

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        soundEngine = SoundEngine(this)

        canvasView = DrawingView(this).apply {
            onSoundTriggered = { sound -> soundEngine.play(sound) }
            onSelectionChanged = { shape -> updateSelectionUi(shape) }
        }
        canvasParams = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        wm.addView(canvasView, canvasParams)

        buildToolbar()
        rootParams = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        rootParams.x = dp(8)
        rootParams.y = dp(48)
        wm.addView(root, rootParams)

        selectTool(Tool.SELECT)
        selectColor(Neon.CYAN, applyToSelected = false)
        updateSelectionUi(canvasView.getSelectedShape())
        updateLabelsButton()
        setMode(OverlayMode.EDIT)
    }

    private fun overlayParams(w: Int, h: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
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
            .setContentText("Lines & Circles overlay with voice sounds. Tap STOP to close.")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "STOP", stop)
            .build()
        startForeground(42, notification)
    }

    private fun buildToolbar() {
        root = LinearLayout(this)

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = rounded(Neon.PANEL, 16, Neon.PURPLE)
        }

        // Header row (always visible)
        val title = chip("NK DRAW", weight = 2.2f) {}
        title.setTextColor(Neon.CYAN)
        makeDraggable(title) {}
        panel.addView(row(listOf(
            title,
            chip("\u2014", weight = 0.9f) { setMinimized(true) },
            chip("\u2715", weight = 0.9f) { stopSelf() }
        )))

        // 3 Mode pills: EDIT | PLAY | LOCK (always visible)
        OverlayMode.entries.forEach { m ->
            modeButtons[m] = chip(m.label) { setMode(m) }
        }
        panel.addView(row(modeButtons.values.toList()))

        // Small hint shown in PLAY mode
        playHintBar = TextView(this).apply {
            text = "Tap or swipe lines: Long \u2022 Medium \u2022 Short"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Neon.GREEN)
            setPadding(dp(4), dp(4), dp(4), dp(2))
            visibility = View.GONE
        }
        panel.addView(playHintBar, LinearLayout.LayoutParams(dp(276), LinearLayout.LayoutParams.WRAP_CONTENT))

        // Full EDIT controls section
        editControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Tool row: Move | Line | Circle | 3 Lines preset
        Tool.entries.forEach { t ->
            toolButtons[t] = chip(t.label) { selectTool(t) }
        }
        val preset3Lines = chip("3 Lines") {
            canvasView.addThreeLinesPreset()
            selectTool(Tool.SELECT)
        }.apply {
            setTextColor(Neon.GOLD)
            background = rounded(Neon.CHIP, 8, Neon.GOLD)
        }
        editControls.addView(row(toolButtons.values.toList() + preset3Lines))

        // Selected shape status label
        selectedLabel = TextView(this).apply {
            text = "Tap a line/circle to set sound"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Neon.MUTED)
            setPadding(dp(4), dp(4), dp(4), dp(2))
        }
        editControls.addView(selectedLabel, LinearLayout.LayoutParams(dp(276), LinearLayout.LayoutParams.WRAP_CONTENT))

        // Sound assignment row: Off | Long | Medium | Short
        SoundType.entries.forEach { s ->
            soundButtons[s] = chip(s.label) {
                canvasView.setSelectedSound(s)
                if (s != SoundType.NONE) soundEngine.play(s)
            }
        }
        soundRow = row(soundButtons.values.toList())
        editControls.addView(soundRow)

        // Colors + Delete row
        val colorViews = ArrayList<View>(palette.size + 1)
        palette.forEach { c ->
            val dot = View(this).apply {
                setOnClickListener { selectColor(c, applyToSelected = true) }
            }
            colorDots[c] = dot
            colorViews.add(dot)
        }
        val delBtn = chip("Del") { canvasView.deleteSelected() }.apply {
            setTextColor(Neon.ROSE)
            background = rounded(Neon.CHIP, 8, Neon.ROSE)
        }
        colorViews.add(delBtn)
        styleRow = row(colorViews)
        editControls.addView(styleRow)

        // Stroke width slider
        widthBar = SeekBar(this).apply {
            max = 12
            progress = 4
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (updatingWidthBar || !fromUser) return
                    canvasView.previewSelectedWidth(dp(progress + 2).toFloat())
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    widthDragStart = canvasView.snapshotShapes()
                }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val start = widthDragStart
                    widthDragStart = null
                    canvasView.commitWidthChange(start?.first, start?.second)
                }
            })
        }
        editControls.addView(widthBar, LinearLayout.LayoutParams(dp(276), dp(30)))

        panel.addView(editControls)

        // Utility row (compact, adjusts per mode)
        undoButton = chip("Undo") { canvasView.undo() }
        redoButton = chip("Redo") { canvasView.redo() }
        labelsButton = chip("Labels") {
            canvasView.showLabels = !canvasView.showLabels
            updateLabelsButton()
        }
        hideButton = chip("Hide") {
            val show = canvasView.visibility != View.VISIBLE
            if (!show && mode != OverlayMode.LOCK) setMode(OverlayMode.LOCK)
            canvasView.visibility = if (show) View.VISIBLE else View.INVISIBLE
            hideButton.text = if (show) "Hide" else "Show"
        }
        clearButton = chip("Clear") { canvasView.clear() }
        panel.addView(row(listOf(undoButton, redoButton, labelsButton, hideButton, clearButton)))

        // Minimized floating bubble
        bubble = TextView(this).apply {
            text = "NK"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Neon.CYAN)
            background = rounded(Neon.PANEL, 26, Neon.CYAN, strokeDp = 2)
            visibility = View.GONE
        }
        makeDraggable(bubble) { setMinimized(false) }

        root.addView(panel)
        root.addView(bubble, LinearLayout.LayoutParams(dp(52), dp(52)))
    }

    private fun row(views: List<View>): LinearLayout {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(276), dp(36))
        }
        views.forEach { view ->
            val w = (view.tag as? Float) ?: 1f
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w)
            params.setMargins(dp(2), dp(2), dp(2), dp(2))
            line.addView(view, params)
        }
        return line
    }

    private fun chip(label: String, weight: Float = 1f, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            tag = weight
            setTextColor(Neon.TEXT)
            background = rounded(Neon.CHIP, 8)
            setOnClickListener { action() }
        }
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
        if (root.isAttachedToWindow) wm.updateViewLayout(root, rootParams)
    }

    private fun setMinimized(minimized: Boolean) {
        panel.visibility = if (minimized) View.GONE else View.VISIBLE
        bubble.visibility = if (minimized) View.VISIBLE else View.GONE
        updateBubbleStyle()
        root.post { moveToolbar(rootParams.x, rootParams.y) }
    }

    private fun updateBubbleStyle() {
        val (accent, tag) = when (mode) {
            OverlayMode.EDIT -> Neon.CYAN to "EDIT"
            OverlayMode.PLAY -> Neon.GREEN to "PLAY"
            OverlayMode.LOCK -> Neon.PURPLE to "LOCK"
        }
        bubble.text = "NK\n$tag"
        bubble.textSize = 10f
        bubble.setLineSpacing(0f, 1.05f)
        bubble.setTextColor(accent)
        bubble.background = rounded(Neon.PANEL, 26, accent, strokeDp = 2)
    }

    private fun setMode(next: OverlayMode) {
        mode = next
        canvasView.mode = next
        if (next != OverlayMode.LOCK) {
            canvasView.visibility = View.VISIBLE
            hideButton.text = "Hide"
        }

        editControls.visibility = if (next == OverlayMode.EDIT) View.VISIBLE else View.GONE
        playHintBar.visibility = if (next == OverlayMode.PLAY) View.VISIBLE else View.GONE
        val editUtilVis = if (next == OverlayMode.EDIT) View.VISIBLE else View.GONE
        undoButton.visibility = editUtilVis
        redoButton.visibility = editUtilVis
        clearButton.visibility = editUtilVis

        modeButtons.forEach { (m, btn) ->
            val accent = when (m) {
                OverlayMode.EDIT -> Neon.CYAN
                OverlayMode.PLAY -> Neon.GREEN
                OverlayMode.LOCK -> Neon.PURPLE
            }
            val active = m == next
            btn.background = rounded(Neon.CHIP, 8, if (active) accent else 0, strokeDp = 2)
            btn.setTextColor(if (active) accent else Neon.MUTED)
        }

        applyTouchMode()
        updateBubbleStyle()
        if (canvasView.isAttachedToWindow) wm.updateViewLayout(canvasView, canvasParams)
        root.post { moveToolbar(rootParams.x, rootParams.y) }
    }

    private fun selectTool(tool: Tool) {
        canvasView.tool = tool
        toolButtons.forEach { (t, btn) ->
            val active = t == tool
            btn.background = rounded(Neon.CHIP, 8, if (active) Neon.CYAN else 0)
            btn.setTextColor(if (active) Neon.CYAN else Neon.TEXT)
        }
    }

    private fun selectColor(color: Int, applyToSelected: Boolean) {
        if (applyToSelected) {
            canvasView.setSelectedColor(color)
        } else {
            canvasView.defaultColor = color
        }
        highlightColor(color)
    }

    private fun highlightColor(color: Int) {
        colorDots.forEach { (c, dot) ->
            dot.background = rounded(c, 18, if (c == color) Neon.TEXT else 0, strokeDp = 2)
            dot.alpha = if (c == color) 1f else 0.45f
        }
    }

    private fun updateLabelsButton() {
        val on = canvasView.showLabels
        labelsButton.setTextColor(if (on) Neon.CYAN else Neon.MUTED)
        labelsButton.background = rounded(Neon.CHIP, 8, if (on) Neon.CYAN else 0)
    }

    private fun updateSelectionUi(shape: ShapeItem?) {
        val hasSelection = shape != null
        soundRow.alpha = if (hasSelection) 1f else 0.4f
        styleRow.alpha = if (hasSelection) 1f else 0.6f

        if (shape == null) {
            selectedLabel.text = "Tap a line or circle to move or set sound"
            selectedLabel.setTextColor(Neon.MUTED)
            soundButtons.forEach { (_, btn) ->
                btn.isEnabled = false
                btn.background = rounded(Neon.CHIP, 8)
                btn.setTextColor(Neon.MUTED)
            }
            highlightColor(canvasView.defaultColor)
            return
        }

        selectedLabel.text = "Selected: ${shape.name} (${shape.kind.name.lowercase()}) \u2022 Sound: ${shape.sound.label}"
        selectedLabel.setTextColor(Neon.TEXT)
        soundButtons.forEach { (s, btn) ->
            btn.isEnabled = true
            val active = s == shape.sound
            val accent = when (s) {
                SoundType.LONG -> Neon.CYAN
                SoundType.MEDIUM -> Neon.PURPLE
                SoundType.SHORT -> Neon.GOLD
                SoundType.NONE -> Neon.MUTED
            }
            btn.background = rounded(Neon.CHIP, 8, if (active) accent else 0, strokeDp = 2)
            btn.setTextColor(if (active) accent else Neon.TEXT)
        }
        highlightColor(shape.color)

        updatingWidthBar = true
        val progress = ((shape.strokeWidth / resources.displayMetrics.density).toInt() - 2).coerceIn(0, widthBar.max)
        widthBar.progress = progress
        updatingWidthBar = false
    }

    private fun applyTouchMode() {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        canvasParams.flags = if (mode == OverlayMode.LOCK) {
            base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            base
        }
        // Android 12+ blocks touches through an opaque overlay, so lower its opacity when locked.
        canvasParams.alpha = if (mode == OverlayMode.LOCK && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
        if (::soundEngine.isInitialized) soundEngine.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val ACTION_STOP = "com.nkdraw.overlay.STOP"
    }
}

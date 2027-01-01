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
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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
    private lateinit var modeHintBar: TextView
    private lateinit var selectedLabel: TextView
    private lateinit var soundRow: LinearLayout
    private lateinit var styleRow: LinearLayout
    private lateinit var widthBar: SeekBar
    private lateinit var opacityLabel: TextView
    private lateinit var opacityBar: SeekBar
    private lateinit var hideButton: TextView
    private lateinit var labelsButton: TextView
    private lateinit var undoButton: TextView
    private lateinit var redoButton: TextView
    private lateinit var clearButton: TextView

    private val modeButtons = LinkedHashMap<OverlayMode, TextView>()
    private val toolButtons = LinkedHashMap<Tool, TextView>()
    private val soundButtons = LinkedHashMap<SoundType, TextView>()
    private val colorDots = LinkedHashMap<Int, View>()

    // Invisible per-shape touch windows used ONLY in PASS_SOUND mode.
    private val touchStrips = ArrayList<View>()
    private val stripCooldownAt = HashMap<Int, Long>()

    private var mode = OverlayMode.EDIT
    private var destroyed = false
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
            onCanvasResized = {
                val pct = ((canvasView.shapeAlpha * 100f).toInt()).coerceIn(15, 100)
                if (::opacityBar.isInitialized) opacityBar.progress = pct - 15
                if (::opacityLabel.isInitialized) opacityLabel.text = "Opacity $pct%"
                if (mode == OverlayMode.PASS_SOUND && visibility == View.VISIBLE) {
                    post { rebuildTouchStrips() }
                }
            }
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

        // 4 Mode pills: EDIT | PLAY | PASS | LOCK (always visible)
        OverlayMode.entries.forEach { m ->
            modeButtons[m] = chip(m.label, textSizeSp = 11f) { setMode(m) }
        }
        panel.addView(row(modeButtons.values.toList()))

        // Mode hint line (shown in PLAY and PASS modes)
        modeHintBar = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(2))
            visibility = View.GONE
        }
        panel.addView(modeHintBar, LinearLayout.LayoutParams(dp(276), LinearLayout.LayoutParams.WRAP_CONTENT))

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
            text = "Tap a line or circle to move or set sound"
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

        // Line transparency / opacity slider
        val opacityRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        opacityLabel = TextView(this).apply {
            text = "Opacity ${(canvasView.shapeAlpha * 100).toInt()}%"
            textSize = 11f
            setTextColor(Neon.MUTED)
            setPadding(dp(4), 0, dp(4), 0)
        }
        opacityBar = SeekBar(this).apply {
            max = 85 // maps to 15% .. 100%
            progress = ((canvasView.shapeAlpha * 100f).toInt() - 15).coerceIn(0, 85)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = (progress + 15).coerceIn(15, 100)
                    opacityLabel.text = "Opacity $pct%"
                    if (fromUser) canvasView.shapeAlpha = pct / 100f
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    canvasView.commitOpacity()
                }
            })
        }
        opacityRow.addView(opacityLabel, LinearLayout.LayoutParams(dp(78), LinearLayout.LayoutParams.WRAP_CONTENT))
        opacityRow.addView(opacityBar, LinearLayout.LayoutParams(0, dp(28), 1f))
        editControls.addView(opacityRow, LinearLayout.LayoutParams(dp(276), dp(30)))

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
            if (!show) {
                clearTouchStrips()
                if (mode != OverlayMode.LOCK) setMode(OverlayMode.LOCK)
            }
            canvasView.visibility = if (show) View.VISIBLE else View.INVISIBLE
            hideButton.text = if (show) "Hide" else "Show"
            if (show && mode == OverlayMode.PASS_SOUND) rebuildTouchStrips()
        }
        clearButton = chip("Clear") { canvasView.clear() }
        panel.addView(row(listOf(undoButton, redoButton, labelsButton, hideButton, clearButton)))

        // Minimized floating bubble
        bubble = TextView(this).apply {
            gravity = Gravity.CENTER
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

    private fun chip(
        label: String,
        weight: Float = 1f,
        textSizeSp: Float = 12f,
        action: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = textSizeSp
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
            OverlayMode.PASS_SOUND -> Neon.GOLD to "PASS"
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
        val editUtilVis = if (next == OverlayMode.EDIT) View.VISIBLE else View.GONE
        undoButton.visibility = editUtilVis
        redoButton.visibility = editUtilVis
        clearButton.visibility = editUtilVis

        when (next) {
            OverlayMode.PLAY -> {
                modeHintBar.text = "Full screen drag/swipe: Long \u2022 Medium \u2022 Short"
                modeHintBar.setTextColor(Neon.GREEN)
                modeHintBar.visibility = View.VISIBLE
            }
            OverlayMode.PASS_SOUND -> {
                val hasSoundShapes = canvasView.getShapes().any { it.sound != SoundType.NONE }
                modeHintBar.text = if (hasSoundShapes) {
                    "Screen free \u2022 Direct tap on line = sound"
                } else {
                    "No sound lines yet \u2014 assign in EDIT"
                }
                modeHintBar.setTextColor(Neon.GOLD)
                modeHintBar.visibility = View.VISIBLE
            }
            else -> {
                modeHintBar.visibility = View.GONE
            }
        }

        modeButtons.forEach { (m, btn) ->
            val accent = when (m) {
                OverlayMode.EDIT -> Neon.CYAN
                OverlayMode.PLAY -> Neon.GREEN
                OverlayMode.PASS_SOUND -> Neon.GOLD
                OverlayMode.LOCK -> Neon.PURPLE
            }
            val active = m == next
            btn.background = rounded(Neon.CHIP, 8, if (active) accent else 0, strokeDp = 2)
            btn.setTextColor(if (active) accent else Neon.MUTED)
        }

        applyTouchMode()
        updateBubbleStyle()
        if (canvasView.isAttachedToWindow) wm.updateViewLayout(canvasView, canvasParams)

        if (next == OverlayMode.PASS_SOUND && canvasView.visibility == View.VISIBLE) {
            rebuildTouchStrips()
        } else {
            clearTouchStrips()
        }

        root.post { moveToolbar(rootParams.x, rootParams.y) }
    }

    private fun clearTouchStrips() {
        touchStrips.forEach { strip ->
            if (strip.isAttachedToWindow) {
                try {
                    wm.removeView(strip)
                } catch (_: Exception) {
                }
            }
        }
        touchStrips.clear()
        stripCooldownAt.clear()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun rebuildTouchStrips() {
        clearTouchStrips()
        if (mode != OverlayMode.PASS_SOUND || canvasView.visibility != View.VISIBLE) return

        val screenW = if (canvasView.width > 0) canvasView.width else resources.displayMetrics.widthPixels
        val screenH = if (canvasView.height > 0) canvasView.height else resources.displayMetrics.heightPixels
        val soundShapes = canvasView.getShapes().filter { it.sound != SoundType.NONE }
        if (soundShapes.isEmpty()) return

        var addedCount = 0
        for (shape in soundShapes) {
            if (addedCount >= MAX_STRIP_WINDOWS) break
            val rects = computeTouchRects(shape, screenW, screenH)
            for (r in rects) {
                if (addedCount >= MAX_STRIP_WINDOWS) break
                val view = View(this).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnTouchListener { _, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                                triggerStripSound(shape)
                            }
                        }
                        true
                    }
                }
                val params = WindowManager.LayoutParams(
                    r.width,
                    r.height,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = r.x
                    y = r.y
                }
                try {
                    wm.addView(view, params)
                    touchStrips.add(view)
                    addedCount++
                } catch (_: Exception) {
                }
            }
        }

        // Keep toolbar / NK bubble above all touch strips.
        if (touchStrips.isNotEmpty()) {
            root.post {
                if (!destroyed && mode == OverlayMode.PASS_SOUND && root.isAttachedToWindow) {
                    try {
                        wm.removeView(root)
                        wm.addView(root, rootParams)
                        moveToolbar(rootParams.x, rootParams.y)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun triggerStripSound(shape: ShapeItem) {
        val now = SystemClock.uptimeMillis()
        val last = stripCooldownAt[shape.id] ?: 0L
        if (now - last < STRIP_COOLDOWN_MS) return
        stripCooldownAt[shape.id] = now
        canvasView.flashShape(shape.id)
        soundEngine.play(shape.sound)
    }

    private data class StripRect(val x: Int, val y: Int, val width: Int, val height: Int)

    private fun computeTouchRects(s: ShapeItem, screenW: Int, screenH: Int): List<StripRect> {
        val halfThick = max((s.strokeWidth * 0.5f + dp(10)).roundToInt(), dp(18))
        val out = ArrayList<StripRect>()

        fun addClamped(cx: Float, cy: Float, w: Float, h: Float) {
            val left = (cx - w * 0.5f).roundToInt().coerceIn(0, max(0, screenW - dp(8)))
            val top = (cy - h * 0.5f).roundToInt().coerceIn(0, max(0, screenH - dp(8)))
            val rw = w.roundToInt().coerceIn(dp(12), max(dp(12), screenW - left))
            val rh = h.roundToInt().coerceIn(dp(12), max(dp(12), screenH - top))
            out.add(StripRect(left, top, rw, rh))
        }

        if (s.kind == ShapeKind.LINE) {
            val dx = s.x2 - s.x1
            val dy = s.y2 - s.y1
            val len = hypot(dx, dy)
            val snapTol = dp(18).toFloat()
            when {
                abs(dy) <= snapTol -> {
                    val cx = (s.x1 + s.x2) * 0.5f
                    val cy = (s.y1 + s.y2) * 0.5f
                    addClamped(cx, cy, len + dp(12), (halfThick * 2).toFloat())
                }
                abs(dx) <= snapTol -> {
                    val cx = (s.x1 + s.x2) * 0.5f
                    val cy = (s.y1 + s.y2) * 0.5f
                    addClamped(cx, cy, (halfThick * 2).toFloat(), len + dp(12))
                }
                else -> {
                    val tile = (halfThick * 2).coerceIn(dp(32), dp(46)).toFloat()
                    val count = ceil(len / dp(30).toFloat()).toInt().coerceIn(2, 12)
                    for (i in 0 until count) {
                        val t = if (count == 1) 0.5f else i.toFloat() / (count - 1).toFloat()
                        addClamped(s.x1 + dx * t, s.y1 + dy * t, tile, tile)
                    }
                }
            }
        } else {
            val r = s.radius
            if (r < dp(36)) {
                val size = max(r * 2f + dp(16), (halfThick * 2).toFloat())
                addClamped(s.x1, s.y1, size, size)
            } else {
                // Keep center pass-through; place compact touch tiles along the circle edge.
                val circumference = (2.0 * PI * r).toFloat()
                val count = ceil(circumference / dp(42).toFloat()).toInt().coerceIn(6, 12)
                val tile = max(dp(30), halfThick * 2 - dp(4)).toFloat()
                for (i in 0 until count) {
                    val angle = (2.0 * PI * i) / count
                    val px = s.x1 + r * cos(angle).toFloat()
                    val py = s.y1 + r * sin(angle).toFloat()
                    addClamped(px, py, tile, tile)
                }
            }
        }
        return out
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
        val passThroughCanvas = mode == OverlayMode.LOCK || mode == OverlayMode.PASS_SOUND
        canvasParams.flags = if (passThroughCanvas) {
            base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            base
        }
        // Android 12+ blocks touches through an opaque overlay, so lower its opacity when pass-through.
        canvasParams.alpha = if (passThroughCanvas && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.INPUT_SERVICE) as InputManager).maximumObscuringOpacityForTouch
        } else {
            1f
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        root.post {
            moveToolbar(rootParams.x, rootParams.y)
            if (mode == OverlayMode.PASS_SOUND) rebuildTouchStrips()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        clearTouchStrips()
        if (::canvasView.isInitialized && canvasView.isAttachedToWindow) wm.removeView(canvasView)
        if (::root.isInitialized && root.isAttachedToWindow) wm.removeView(root)
        if (::soundEngine.isInitialized) soundEngine.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val ACTION_STOP = "com.nkdraw.overlay.STOP"
        const val MAX_STRIP_WINDOWS = 40
        const val STRIP_COOLDOWN_MS = 180L
    }
}

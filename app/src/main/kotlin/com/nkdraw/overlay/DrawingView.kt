package com.nkdraw.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class DrawingView(context: Context) : View(context) {
    private enum class DragKind { NONE, MOVE, P1, P2 }

    private data class Snapshot(val shapes: List<ShapeItem>, val nextId: Int)

    var mode: OverlayMode = OverlayMode.EDIT
        set(value) {
            field = value
            cancelGesture()
            prevPlayPoints.clear()
            crossedThisDrag.clear()
            invalidate()
        }

    var tool: Tool = Tool.SELECT
        set(value) {
            field = value
            cancelGesture()
            invalidate()
        }

    var defaultColor: Int = Neon.CYAN
    var defaultStrokeWidth: Float = context.dp(5).toFloat()

    var shapeAlpha: Float = 0.70f
        set(value) {
            field = value.coerceIn(0.15f, 1f)
            invalidate()
        }

    fun commitOpacity() {
        persist()
    }

    var showLabels: Boolean = true
        set(value) {
            field = value
            persist()
            invalidate()
        }

    var onSelectionChanged: ((ShapeItem?) -> Unit)? = null
    var onSoundTriggered: ((SoundType) -> Unit)? = null
    var onShapesChanged: (() -> Unit)? = null
    var onCanvasResized: (() -> Unit)? = null

    private var shapes: List<ShapeItem> = emptyList()
    private var nextId: Int = 1
    private var selectedId: Int? = null
    private var savedCanvasW: Int = 0
    private var savedCanvasH: Int = 0
    private var pendingLoad: SavedShapes? = null

    private val undoStack = ArrayList<Snapshot>()
    private val redoStack = ArrayList<Snapshot>()

    // Active EDIT gesture state
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var creating: ShapeItem? = null
    private var dragKind = DragKind.NONE
    private var dragShapeId: Int? = null
    private var dragStartSnapshot: Snapshot? = null
    private var dragOriginShape: ShapeItem? = null
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragMoved = false

    // PLAY mode state (exact drag-crossing + once-per-drag guard)
    private val prevPlayPoints = HashMap<Int, Pair<Float, Float>>()
    private val crossedThisDrag = HashMap<Int, MutableSet<Int>>()
    private val lastPlayedAt = HashMap<Int, Long>()
    private val flashStartAt = HashMap<Int, Long>()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val selectDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2).toFloat()
        color = 0xAAFFFFFF.toInt()
        pathEffect = DashPathEffect(floatArrayOf(context.dp(6).toFloat(), context.dp(4).toFloat()), 0f)
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val handleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2).toFloat()
        color = 0xFFFFFFFF.toInt()
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xD90E1320.toInt()
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1).toFloat()
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.dp(11).toFloat()
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val badgeRect = RectF()

    init {
        pendingLoad = ShapeStorage.load(context)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val pending = pendingLoad
        if (pending != null) {
            pendingLoad = null
            showLabels = pending.showLabels
            shapeAlpha = pending.shapeAlpha
            nextId = pending.nextId
            shapes = if (pending.canvasWidth > 0 && pending.canvasHeight > 0 &&
                (pending.canvasWidth != w || pending.canvasHeight != h)
            ) {
                val sx = w.toFloat() / pending.canvasWidth.toFloat()
                val sy = h.toFloat() / pending.canvasHeight.toFloat()
                pending.shapes.map { rescaleShape(it, sx, sy) }
            } else {
                pending.shapes
            }
            savedCanvasW = w
            savedCanvasH = h
            notifySelection()
            invalidate()
            onCanvasResized?.invoke()
            return
        }

        if (oldw > 0 && oldh > 0 && (oldw != w || oldh != h) && shapes.isNotEmpty()) {
            val sx = w.toFloat() / oldw.toFloat()
            val sy = h.toFloat() / oldh.toFloat()
            shapes = shapes.map { rescaleShape(it, sx, sy) }
            savedCanvasW = w
            savedCanvasH = h
            persist()
            invalidate()
            onCanvasResized?.invoke()
        } else {
            savedCanvasW = w
            savedCanvasH = h
            onCanvasResized?.invoke()
        }
    }

    private fun rescaleShape(s: ShapeItem, sx: Float, sy: Float): ShapeItem {
        return if (s.kind == ShapeKind.LINE) {
            s.scaled(sx, sy)
        } else {
            val rScale = min(sx, sy)
            val dx = (s.x2 - s.x1) * rScale
            val dy = (s.y2 - s.y1) * rScale
            val cx = s.x1 * sx
            val cy = s.y1 * sy
            s.copy(x1 = cx, y1 = cy, x2 = cx + dx, y2 = cy + dy)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var animating = false

        shapes.forEach { s ->
            val flashStart = flashStartAt[s.id]
            val flashFraction = if (flashStart != null) {
                val elapsed = now - flashStart
                if (elapsed < FLASH_DURATION_MS) {
                    animating = true
                    1f - (elapsed.toFloat() / FLASH_DURATION_MS.toFloat())
                } else {
                    flashStartAt.remove(s.id)
                    0f
                }
            } else {
                0f
            }
            drawShape(canvas, s, s.id == selectedId && mode == OverlayMode.EDIT, flashFraction)
        }

        creating?.let { drawShape(canvas, it, isSelected = false, flash = 0.25f) }

        if (animating) postInvalidateOnAnimation()
    }

    private fun drawShape(canvas: Canvas, s: ShapeItem, isSelected: Boolean, flash: Float) {
        if (flash > 0f) {
            glowPaint.color = s.color
            glowPaint.alpha = (flash * 170).toInt().coerceIn(0, 170)
            glowPaint.strokeWidth = s.strokeWidth + context.dp(14) * flash + context.dp(4)
            drawGeometry(canvas, s, glowPaint)
        } else if (isSelected) {
            glowPaint.color = s.color
            glowPaint.alpha = 80
            glowPaint.strokeWidth = s.strokeWidth + context.dp(8)
            drawGeometry(canvas, s, glowPaint)
        }

        strokePaint.color = s.color
        strokePaint.alpha = (shapeAlpha * 255f).toInt().coerceIn(38, 255)
        strokePaint.strokeWidth = s.strokeWidth
        drawGeometry(canvas, s, strokePaint)

        if (isSelected) {
            drawSelectionOverlay(canvas, s)
        }

        if (showLabels) {
            drawBadge(canvas, s, flash)
        }
    }

    private fun drawGeometry(canvas: Canvas, s: ShapeItem, p: Paint) {
        if (s.kind == ShapeKind.LINE) {
            canvas.drawLine(s.x1, s.y1, s.x2, s.y2, p)
        } else {
            val r = s.radius.coerceAtLeast(1f)
            canvas.drawCircle(s.x1, s.y1, r, p)
        }
    }

    private fun drawSelectionOverlay(canvas: Canvas, s: ShapeItem) {
        if (s.kind == ShapeKind.LINE) {
            canvas.drawLine(s.x1, s.y1, s.x2, s.y2, selectDashPaint)
            drawHandle(canvas, s.x1, s.y1, s.color)
            drawHandle(canvas, s.x2, s.y2, s.color)
        } else {
            val r = s.radius.coerceAtLeast(1f)
            canvas.drawCircle(s.x1, s.y1, r, selectDashPaint)
            canvas.drawLine(s.x1, s.y1, s.x2, s.y2, selectDashPaint)
            drawHandle(canvas, s.x1, s.y1, Neon.TEXT, small = true)
            drawHandle(canvas, s.x2, s.y2, s.color)
        }
    }

    private fun drawHandle(canvas: Canvas, x: Float, y: Float, fillColor: Int, small: Boolean = false) {
        val r = context.dp(if (small) 6 else 9).toFloat()
        handleFillPaint.color = fillColor
        canvas.drawCircle(x, y, r, handleFillPaint)
        canvas.drawCircle(x, y, r, handleRingPaint)
    }

    private fun drawBadge(canvas: Canvas, s: ShapeItem, flash: Float) {
        val label = s.badgeText()
        val padH = context.dp(7).toFloat()
        val padV = context.dp(3).toFloat()
        val textW = badgeTextPaint.measureText(label)
        val fm = badgeTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent

        val bx: Float
        val by: Float
        if (s.kind == ShapeKind.LINE) {
            bx = (s.x1 + s.x2) * 0.5f
            by = (s.y1 + s.y2) * 0.5f - s.strokeWidth * 0.5f - context.dp(14)
        } else {
            bx = s.x1
            by = s.y1 - s.radius - s.strokeWidth * 0.5f - context.dp(14)
        }

        val halfW = textW * 0.5f + padH
        val halfH = textH * 0.5f + padV
        val clampedX = bx.coerceIn(halfW + context.dp(4), (width - halfW - context.dp(4)).coerceAtLeast(halfW + context.dp(4)))
        val clampedY = by.coerceIn(halfH + context.dp(4), (height - halfH - context.dp(4)).coerceAtLeast(halfH + context.dp(4)))

        val badgeAlpha = ((0.35f + 0.65f * shapeAlpha) * 255f).toInt().coerceIn(90, 255)
        badgeRect.set(clampedX - halfW, clampedY - halfH, clampedX + halfW, clampedY + halfH)
        badgeBgPaint.color = if (flash > 0f) 0xEE183848.toInt() else 0xD90E1320.toInt()
        badgeBgPaint.alpha = if (flash > 0f) 240 else (badgeAlpha * 0.85f).toInt()
        badgeStrokePaint.color = if (s.sound != SoundType.NONE) s.color else Neon.MUTED
        badgeStrokePaint.alpha = badgeAlpha
        canvas.drawRoundRect(badgeRect, context.dp(8).toFloat(), context.dp(8).toFloat(), badgeBgPaint)
        canvas.drawRoundRect(badgeRect, context.dp(8).toFloat(), context.dp(8).toFloat(), badgeStrokePaint)

        badgeTextPaint.color = if (s.sound != SoundType.NONE) Neon.TEXT else Neon.MUTED
        badgeTextPaint.alpha = badgeAlpha
        val baseline = clampedY - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(label, clampedX, baseline, badgeTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return when (mode) {
            OverlayMode.PLAY -> handlePlayTouch(event)
            OverlayMode.EDIT -> handleEditTouch(event)
            OverlayMode.PASS_SOUND, OverlayMode.LOCK -> false
        }
    }

    private fun handlePlayTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                prevPlayPoints[pid] = x to y
                crossedThisDrag[pid] = HashSet()
                checkPlayCrossing(pid, x, y, x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val cx = event.getX(i)
                    val cy = event.getY(i)
                    val prev = prevPlayPoints[pid] ?: (cx to cy)
                    checkPlayCrossing(pid, prev.first, prev.second, cx, cy)
                    prevPlayPoints[pid] = cx to cy
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(event.actionIndex)
                prevPlayPoints.remove(pid)
                crossedThisDrag.remove(pid)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                prevPlayPoints.clear()
                crossedThisDrag.clear()
            }
        }
        return true
    }

    /**
     * Checks both direct band hits and exact segment-crossing intersections from (px, py) to (cx, cy),
     * so fast flick drags never miss a line, and each shape plays STRICTLY ONCE per drag gesture.
     */
    private fun checkPlayCrossing(pid: Int, px: Float, py: Float, cx: Float, cy: Float) {
        val triggered = crossedThisDrag.getOrPut(pid) { HashSet() }
        val candidates = shapes.filter { it.sound != SoundType.NONE && it.id !in triggered }
        if (candidates.isEmpty()) return

        val crossed = ArrayList<Pair<Float, ShapeItem>>()
        for (s in candidates) {
            val tol = max(s.strokeWidth * 0.5f + context.dp(8), context.dp(18).toFloat())
            val hit = if (s.kind == ShapeKind.LINE) {
                segmentsIntersect(px, py, cx, cy, s.x1, s.y1, s.x2, s.y2) ||
                    pointToSegmentDistance(cx, cy, s.x1, s.y1, s.x2, s.y2) <= tol
            } else {
                val r = s.radius
                val dPrev = hypot(px - s.x1, py - s.y1)
                val dCurr = hypot(cx - s.x1, cy - s.y1)
                ((dPrev - r) * (dCurr - r) <= 0f) || abs(dCurr - r) <= tol
            }
            if (hit) {
                val distSq = if (s.kind == ShapeKind.LINE) {
                    val mx = (s.x1 + s.x2) * 0.5f
                    val my = (s.y1 + s.y2) * 0.5f
                    (mx - px) * (mx - px) + (my - py) * (my - py)
                } else {
                    val d = hypot(px - s.x1, py - s.y1) - s.radius
                    d * d
                }
                crossed.add(distSq to s)
            }
        }

        if (crossed.isEmpty()) return
        crossed.sortBy { it.first }
        val now = SystemClock.uptimeMillis()
        for ((_, s) in crossed) {
            triggered.add(s.id)
            val last = lastPlayedAt[s.id] ?: 0L
            if (now - last >= PLAY_COOLDOWN_MS) {
                lastPlayedAt[s.id] = now
                flashShape(s.id)
                onSoundTriggered?.invoke(s.sound)
            }
        }
    }

    private fun segmentsIntersect(
        ax: Float, ay: Float, bx: Float, by: Float,
        cx: Float, cy: Float, dx: Float, dy: Float
    ): Boolean {
        fun cross(ox: Float, oy: Float, px: Float, py: Float, qx: Float, qy: Float): Float =
            (px - ox) * (qy - oy) - (py - oy) * (qx - ox)

        fun onSeg(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float): Boolean =
            px in min(qx, rx) - 0.5f..max(qx, rx) + 0.5f &&
                py in min(qy, ry) - 0.5f..max(qy, ry) + 0.5f

        val d1 = cross(cx, cy, dx, dy, ax, ay)
        val d2 = cross(cx, cy, dx, dy, bx, by)
        val d3 = cross(ax, ay, bx, by, cx, cy)
        val d4 = cross(ax, ay, bx, by, dx, dy)

        if (((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
        ) {
            return true
        }
        val eps = 0.001f
        return (abs(d1) <= eps && onSeg(ax, ay, cx, cy, dx, dy)) ||
            (abs(d2) <= eps && onSeg(bx, by, cx, cy, dx, dy)) ||
            (abs(d3) <= eps && onSeg(cx, cy, ax, ay, bx, by)) ||
            (abs(d4) <= eps && onSeg(dx, dy, ax, ay, bx, by))
    }

    private fun handleEditTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                val x = event.x
                val y = event.y
                dragDownX = x
                dragDownY = y
                dragMoved = false

                if (tool == Tool.SELECT) {
                    beginSelectOrDrag(x, y)
                } else {
                    val kind = if (tool == Tool.LINE) ShapeKind.LINE else ShapeKind.CIRCLE
                    val prefix = if (kind == ShapeKind.LINE) "L" else "C"
                    val name = "$prefix${nextNumberFor(kind)}"
                    creating = ShapeItem(
                        id = nextId,
                        kind = kind,
                        name = name,
                        x1 = x,
                        y1 = y,
                        x2 = x,
                        y2 = y,
                        color = defaultColor,
                        strokeWidth = defaultStrokeWidth,
                        sound = SoundType.NONE
                    )
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointerId)
                if (i >= 0) {
                    val x = event.getX(i)
                    val y = event.getY(i)
                    val c = creating
                    if (c != null) {
                        creating = c.copy(x2 = x, y2 = y)
                    } else {
                        updateDrag(x, y)
                    }
                }
            }
            MotionEvent.ACTION_UP -> finishEditGesture()
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointerId) finishEditGesture()
            }
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        invalidate()
        return true
    }

    private fun beginSelectOrDrag(x: Float, y: Float) {
        val handleTol = context.dp(30).toFloat()
        val selected = shapes.firstOrNull { it.id == selectedId }
        if (selected != null) {
            val handle = hitHandle(selected, x, y, handleTol)
            if (handle != DragKind.NONE) {
                startDrag(selected, handle)
                return
            }
        }

        val hit = hitTestShape(x, y, preferSound = false)
        if (hit != null) {
            selectedId = hit.id
            notifySelection()
            val handle = hitHandle(hit, x, y, handleTol)
            startDrag(hit, if (handle != DragKind.NONE) handle else DragKind.MOVE)
        } else {
            selectedId = null
            notifySelection()
            dragKind = DragKind.NONE
            dragShapeId = null
            dragOriginShape = null
            dragStartSnapshot = null
        }
    }

    private fun hitHandle(s: ShapeItem, x: Float, y: Float, tol: Float): DragKind {
        return when (s.kind) {
            ShapeKind.LINE -> {
                val d1 = hypot(x - s.x1, y - s.y1)
                val d2 = hypot(x - s.x2, y - s.y2)
                when {
                    d1 <= tol && d1 <= d2 -> DragKind.P1
                    d2 <= tol -> DragKind.P2
                    else -> DragKind.NONE
                }
            }
            ShapeKind.CIRCLE -> {
                if (hypot(x - s.x2, y - s.y2) <= tol) DragKind.P2 else DragKind.NONE
            }
        }
    }

    private fun startDrag(s: ShapeItem, kind: DragKind) {
        dragKind = kind
        dragShapeId = s.id
        dragOriginShape = s
        dragStartSnapshot = Snapshot(shapes, nextId)
        dragMoved = false
    }

    private fun updateDrag(x: Float, y: Float) {
        val id = dragShapeId ?: return
        val origin = dragOriginShape ?: return
        if (dragKind == DragKind.NONE) return

        val dx = x - dragDownX
        val dy = y - dragDownY
        if (!dragMoved && hypot(dx, dy) < context.dp(3)) return
        dragMoved = true

        val updated = when (dragKind) {
            DragKind.MOVE -> origin.translated(dx, dy)
            DragKind.P1 -> origin.copy(x1 = x, y1 = y)
            DragKind.P2 -> origin.copy(x2 = x, y2 = y)
            DragKind.NONE -> origin
        }

        val minSize = context.dp(18).toFloat()
        val safe = if (hypot(updated.x2 - updated.x1, updated.y2 - updated.y1) < minSize && dragKind != DragKind.MOVE) {
            return
        } else {
            updated
        }

        shapes = shapes.map { if (it.id == id) safe else it }
    }

    private fun finishEditGesture() {
        val c = creating
        if (c != null) {
            val minLen = context.dp(12).toFloat()
            if (hypot(c.x2 - c.x1, c.y2 - c.y1) >= minLen) {
                pushUndo(Snapshot(shapes, nextId))
                shapes = shapes + c
                nextId += 1
                selectedId = c.id
                notifySelection()
                persist()
            }
            creating = null
        } else if (dragMoved) {
            dragStartSnapshot?.let { pushUndo(it) }
            persist()
            notifySelection()
        }
        cancelGesture(clearCreating = false)
        invalidate()
    }

    private fun cancelGesture(clearCreating: Boolean = true) {
        if (clearCreating) creating = null
        dragKind = DragKind.NONE
        dragShapeId = null
        dragOriginShape = null
        dragStartSnapshot = null
        dragMoved = false
        pointerId = MotionEvent.INVALID_POINTER_ID
    }

    private fun hitTestShape(x: Float, y: Float, preferSound: Boolean): ShapeItem? {
        val candidates = if (preferSound) {
            shapes.asReversed().sortedByDescending { it.sound != SoundType.NONE }
        } else {
            shapes.asReversed()
        }

        // Pass 1: stroke hits (lines & circle outlines)
        candidates.forEach { s ->
            val tol = max(s.strokeWidth * 0.5f + context.dp(10), context.dp(24).toFloat())
            val hit = if (s.kind == ShapeKind.LINE) {
                pointToSegmentDistance(x, y, s.x1, s.y1, s.x2, s.y2) <= tol
            } else {
                abs(hypot(x - s.x1, y - s.y1) - s.radius) <= tol
            }
            if (hit) return s
        }

        // Pass 2: interior of circles
        candidates.forEach { s ->
            if (s.kind == ShapeKind.CIRCLE && hypot(x - s.x1, y - s.y1) <= s.radius) {
                return s
            }
        }
        return null
    }

    private fun pointToSegmentDistance(
        px: Float, py: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float
    ): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 0.0001f) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = x1 + t * dx
        val projY = y1 + t * dy
        return hypot(px - projX, py - projY)
    }

    private fun nextNumberFor(kind: ShapeKind): Int {
        val prefix = if (kind == ShapeKind.LINE) "L" else "C"
        val used = shapes.mapNotNull {
            if (it.kind == kind && it.name.startsWith(prefix)) it.name.drop(1).toIntOrNull() else null
        }.toSet()
        var n = 1
        while (n in used) n++
        return n
    }

    private fun pushUndo(snap: Snapshot) {
        undoStack.add(snap)
        if (undoStack.size > 100) undoStack.removeAt(0)
        redoStack.clear()
    }

    private fun persist() {
        val w = if (width > 0) width else savedCanvasW
        val h = if (height > 0) height else savedCanvasH
        ShapeStorage.save(context, shapes, nextId, w, h, showLabels, shapeAlpha)
        onShapesChanged?.invoke()
    }

    private fun notifySelection() {
        onSelectionChanged?.invoke(getSelectedShape())
    }

    fun getSelectedShape(): ShapeItem? = shapes.firstOrNull { it.id == selectedId }

    fun getShapes(): List<ShapeItem> = shapes

    fun flashShape(id: Int) {
        flashStartAt[id] = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    fun addThreeLinesPreset() {
        val w = if (width > 0) width.toFloat() else resources.displayMetrics.widthPixels.toFloat()
        val h = if (height > 0) height.toFloat() else resources.displayMetrics.heightPixels.toFloat()
        val left = w * 0.14f
        val right = w * 0.86f
        val ys = listOf(h * 0.36f, h * 0.50f, h * 0.64f)
        val usedNums = shapes.mapNotNull {
            if (it.kind == ShapeKind.LINE && it.name.startsWith("L")) it.name.drop(1).toIntOrNull() else null
        }.toMutableSet()
        fun nextLineName(): String {
            var n = 1
            while (n in usedNums) n++
            usedNums.add(n)
            return "L$n"
        }

        val presets = listOf(
            Triple(nextLineName(), Neon.CYAN, SoundType.LONG),
            Triple(nextLineName(), Neon.PURPLE, SoundType.MEDIUM),
            Triple(nextLineName(), Neon.GOLD, SoundType.SHORT)
        )

        pushUndo(Snapshot(shapes, nextId))
        val added = ArrayList<ShapeItem>(3)
        for (i in 0 until 3) {
            val (name, color, sound) = presets[i]
            added.add(
                ShapeItem(
                    id = nextId++,
                    kind = ShapeKind.LINE,
                    name = name,
                    x1 = left,
                    y1 = ys[i],
                    x2 = right,
                    y2 = ys[i],
                    color = color,
                    strokeWidth = defaultStrokeWidth,
                    sound = sound
                )
            )
        }
        shapes = shapes + added
        selectedId = added.firstOrNull()?.id
        persist()
        notifySelection()
        invalidate()
    }

    fun setSelectedSound(sound: SoundType) {
        val id = selectedId ?: return
        val current = shapes.firstOrNull { it.id == id } ?: return
        if (current.sound != sound) {
            pushUndo(Snapshot(shapes, nextId))
            shapes = shapes.map { if (it.id == id) it.copy(sound = sound) else it }
            persist()
            notifySelection()
        }
        flashShape(id)
        invalidate()
    }

    fun setSelectedColor(color: Int) {
        defaultColor = color
        val id = selectedId ?: return
        val current = shapes.firstOrNull { it.id == id } ?: return
        if (current.color == color) return
        pushUndo(Snapshot(shapes, nextId))
        shapes = shapes.map { if (it.id == id) it.copy(color = color) else it }
        persist()
        notifySelection()
        invalidate()
    }

    fun previewSelectedWidth(widthPx: Float) {
        defaultStrokeWidth = widthPx
        val id = selectedId ?: return
        shapes = shapes.map { if (it.id == id) it.copy(strokeWidth = widthPx) else it }
        invalidate()
    }

    fun commitWidthChange(previousSnapshotShapes: List<ShapeItem>?, previousNextId: Int?) {
        val id = selectedId ?: return
        if (previousSnapshotShapes != null && previousNextId != null && previousSnapshotShapes != shapes) {
            pushUndo(Snapshot(previousSnapshotShapes, previousNextId))
        }
        if (shapes.any { it.id == id }) {
            persist()
            notifySelection()
        }
    }

    fun snapshotShapes(): Pair<List<ShapeItem>, Int> = shapes to nextId

    fun deleteSelected() {
        val id = selectedId ?: return
        if (shapes.none { it.id == id }) return
        pushUndo(Snapshot(shapes, nextId))
        shapes = shapes.filterNot { it.id == id }
        selectedId = null
        persist()
        notifySelection()
        invalidate()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(Snapshot(shapes, nextId))
        val prev = undoStack.removeAt(undoStack.lastIndex)
        shapes = prev.shapes
        nextId = prev.nextId
        if (shapes.none { it.id == selectedId }) selectedId = null
        persist()
        notifySelection()
        invalidate()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(Snapshot(shapes, nextId))
        val next = redoStack.removeAt(redoStack.lastIndex)
        shapes = next.shapes
        nextId = next.nextId
        if (shapes.none { it.id == selectedId }) selectedId = null
        persist()
        notifySelection()
        invalidate()
    }

    fun clear() {
        if (shapes.isEmpty()) return
        pushUndo(Snapshot(shapes, nextId))
        shapes = emptyList()
        selectedId = null
        persist()
        notifySelection()
        invalidate()
    }

    private companion object {
        const val PLAY_COOLDOWN_MS = 180L
        const val FLASH_DURATION_MS = 280L
    }
}

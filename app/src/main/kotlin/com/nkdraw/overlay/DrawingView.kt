package com.nkdraw.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class Tool(val label: String) {
    PEN("Pen"), MARKER("Marker"), LINE("Line"), ARROW("Arrow"),
    RECT("Box"), CIRCLE("Circle"), ERASER("Eraser")
}

class DrawingView(context: Context) : View(context) {
    private class Stroke(val path: Path, val color: Int, val width: Float, val tool: Tool)

    var tool = Tool.PEN
    var color = Neon.CYAN
    var brushWidth = context.dp(4).toFloat()

    // Each history entry is a full snapshot, so Clear can be undone too.
    private var strokes: List<Stroke> = emptyList()
    private val undoStack = ArrayList<List<Stroke>>()
    private val redoStack = ArrayList<List<Stroke>>()

    private var active: Stroke? = null
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var startX = 0f
    private var startY = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clearMode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)

    override fun onDraw(canvas: Canvas) {
        // Separate layer so the eraser only clears our strokes.
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        strokes.forEach { render(canvas, it) }
        active?.let { render(canvas, it) }
        canvas.restoreToCount(layer)
    }

    private fun render(canvas: Canvas, s: Stroke) {
        paint.color = s.color
        if (s.tool == Tool.MARKER) paint.alpha = 100
        paint.strokeWidth = when (s.tool) {
            Tool.MARKER -> s.width * 3
            Tool.ERASER -> s.width * 4
            else -> s.width
        }
        paint.xfermode = if (s.tool == Tool.ERASER) clearMode else null
        canvas.drawPath(s.path, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                startX = event.x
                startY = event.y
                val path = Path()
                path.moveTo(startX, startY)
                path.lineTo(startX + 0.1f, startY)
                active = Stroke(path, color, brushWidth, tool)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointerId)
                val s = active
                if (i >= 0 && s != null) {
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (s.tool == Tool.PEN || s.tool == Tool.MARKER || s.tool == Tool.ERASER) {
                        s.path.lineTo(x, y)
                    } else {
                        active = Stroke(shape(s.tool, x, y, s.width), s.color, s.width, s.tool)
                    }
                }
            }
            MotionEvent.ACTION_UP -> finishStroke()
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointerId) finishStroke()
            }
            MotionEvent.ACTION_CANCEL -> active = null
        }
        invalidate()
        return true
    }

    private fun finishStroke() {
        val done = active
        if (done != null) commit(strokes + done)
        active = null
        pointerId = MotionEvent.INVALID_POINTER_ID
    }

    private fun shape(t: Tool, x: Float, y: Float, width: Float): Path {
        val path = Path()
        val left = minOf(startX, x)
        val top = minOf(startY, y)
        val right = maxOf(startX, x)
        val bottom = maxOf(startY, y)
        when (t) {
            Tool.RECT -> path.addRect(left, top, right, bottom, Path.Direction.CW)
            Tool.CIRCLE -> path.addOval(left, top, right, bottom, Path.Direction.CW)
            else -> {
                path.moveTo(startX, startY)
                path.lineTo(x, y)
                if (t == Tool.ARROW) {
                    val angle = atan2(y - startY, x - startX)
                    val head = context.dp(14) + width
                    for (side in listOf(-1f, 1f)) {
                        val a = angle + side * 2.6f
                        path.moveTo(x, y)
                        path.lineTo(x + head * cos(a), y + head * sin(a))
                    }
                }
            }
        }
        return path
    }

    private fun commit(next: List<Stroke>) {
        undoStack.add(strokes)
        if (undoStack.size > 100) undoStack.removeAt(0)
        redoStack.clear()
        strokes = next
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(strokes)
        strokes = undoStack.removeAt(undoStack.lastIndex)
        invalidate()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(strokes)
        strokes = redoStack.removeAt(redoStack.lastIndex)
        invalidate()
    }

    fun clear() {
        if (strokes.isEmpty()) return
        commit(emptyList())
        invalidate()
    }
}

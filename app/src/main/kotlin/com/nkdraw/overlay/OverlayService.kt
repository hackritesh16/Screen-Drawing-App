package com.nkdraw.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var canvasView: DrawingView
    private lateinit var canvasParams: WindowManager.LayoutParams
    private lateinit var toolbar: LinearLayout
    private lateinit var toolbarParams: WindowManager.LayoutParams
    private var drawingEnabled = false
    private var currentColor = 0xFF00E5FF.toInt()

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        canvasView = DrawingView()
        canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(canvasView, canvasParams)
        buildToolbar()
    }

    private fun buildToolbar() {
        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(8, 6, 8, 6)
            setBackgroundColor(0xEE101522.toInt())
        }
        val label = TextView(this).apply {
            text = "NK"
            textSize = 16f
            setTextColor(0xFF00E5FF.toInt())
            setPadding(8, 0, 8, 0)
        }
        val draw = makeButton("DRAW") {
            drawingEnabled = !drawingEnabled
            updateCanvasTouch()
            drawModeText()
        }
        val lock = makeButton("LOCK") {
            drawingEnabled = false
            updateCanvasTouch()
            drawModeText()
        }
        val undo = makeButton("UNDO") { canvasView.undo() }
        val clear = makeButton("CLEAR") { canvasView.clear() }
        val color = makeButton("COLOR") {
            currentColor = if (currentColor == 0xFF00E5FF.toInt()) 0xFF9B5CFF.toInt() else 0xFF00E5FF.toInt()
            canvasView.color = currentColor
        }
        val close = makeButton("×") { stopSelf() }
        toolbar.addView(label)
        toolbar.addView(draw)
        toolbar.addView(lock)
        toolbar.addView(undo)
        toolbar.addView(clear)
        toolbar.addView(color)
        toolbar.addView(close)
        toolbarParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 70 }
        wm.addView(toolbar, toolbarParams)
        toolbar.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                if (e.action == MotionEvent.ACTION_DOWN) {
                    downX = e.rawX; downY = e.rawY
                    startX = toolbarParams.x; startY = toolbarParams.y
                    return false
                }
                if (e.action == MotionEvent.ACTION_MOVE) {
                    toolbarParams.x = startX + (e.rawX - downX).toInt()
                    toolbarParams.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(toolbar, toolbarParams)
                    return true
                }
                return false
            }
        })
    }

    private fun makeButton(text: String, action: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 10f
            minWidth = 0
            minimumWidth = 0
            setPadding(7, 2, 7, 2)
            setTextColor(0xFFF4F7FF.toInt())
            setOnClickListener { action() }
        }

    private fun drawModeText() {
        // The DRAW/LOCK controls remain visible; the canvas touch state is the source of truth.
    }

    private fun updateCanvasTouch() {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            if (drawingEnabled) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        canvasParams.flags = flags
        wm.updateViewLayout(canvasView, canvasParams)
    }

    override fun onDestroy() {
        if (::canvasView.isInitialized) wm.removeView(canvasView)
        if (::toolbar.isInitialized) wm.removeView(toolbar)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class DrawingView : View(this@OverlayService) {
        private data class Stroke(val path: Path, val color: Int, val width: Float)
        private val strokes = mutableListOf<Stroke>()
        private var activePath: Path? = null
        var color: Int = currentColor
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 7f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            strokes.forEach {
                paint.color = it.color
                paint.strokeWidth = it.width
                canvas.drawPath(it.path, paint)
            }
            activePath?.let {
                paint.color = color
                paint.strokeWidth = 7f
                canvas.drawPath(it, paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    activePath = Path().apply { moveTo(event.x, event.y) }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    activePath?.lineTo(event.x, event.y)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    activePath?.let { strokes.add(Stroke(it, color, 7f)) }
                    activePath = null
                    invalidate()
                    return true
                }
            }
            return true
        }

        fun undo() { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex); invalidate() }
        fun clear() { strokes.clear(); activePath = null; invalidate() }
    }
}

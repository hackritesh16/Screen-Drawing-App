package com.nkdraw.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var canvasView: DrawingView
    private lateinit var canvasParams: WindowManager.LayoutParams
    private lateinit var toolbar: LinearLayout
    private lateinit var toolbarParams: WindowManager.LayoutParams
    private var drawingEnabled = false
    private var currentColor = 0xFF00E5FF.toInt()
    private var brushWidth = 7f
    private var drawingsVisible = true

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        canvasView = DrawingView()
        canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(canvasView, canvasParams)
        buildToolbar()
    }

    private fun startAsForeground() {
        val channelId = "nk_draw_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "NK DRAW overlay", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }.setContentTitle("NK DRAW is active")
            .setContentText("Your drawing toolbar is available over other apps.")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setOngoing(true)
            .build()
        startForeground(42, notification)
    }

    private fun buildToolbar() {
        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(7, 5, 7, 5)
            setBackgroundColor(0xF2101522.toInt())
        }
        val heading = TextView(this).apply {
            text = "  NK DRAW  •  Drag this bar to move"
            textSize = 12f
            setTextColor(0xFF00E5FF.toInt())
            setPadding(5, 3, 5, 5)
        }
        toolbar.addView(heading)
        val rowOne = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rowOne.addView(makeButton("DRAW") {
            drawingEnabled = true
            updateCanvasTouch()
        })
        rowOne.addView(makeButton("LOCK") {
            drawingEnabled = false
            updateCanvasTouch()
        })
        rowOne.addView(makeButton("PEN") { canvasView.mode = DrawMode.PEN })
        rowOne.addView(makeButton("LINE") { canvasView.mode = DrawMode.LINE })
        rowOne.addView(makeButton("CIRCLE") { canvasView.mode = DrawMode.CIRCLE })
        rowOne.addView(makeButton("RECT") { canvasView.mode = DrawMode.RECT })
        rowOne.addView(makeButton("ARROW") { canvasView.mode = DrawMode.ARROW })
        val rowTwo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rowTwo.addView(makeButton("UNDO") { canvasView.undo() })
        rowTwo.addView(makeButton("CLEAR") { canvasView.clear() })
        rowTwo.addView(makeButton("COLOR") {
            currentColor = when (currentColor) {
                0xFF00E5FF.toInt() -> 0xFF9B5CFF.toInt()
                0xFF9B5CFF.toInt() -> 0xFFFFD54F.toInt()
                else -> 0xFF00E5FF.toInt()
            }
            canvasView.color = currentColor
        })
        rowTwo.addView(makeButton("SIZE−") {
            brushWidth = (brushWidth - 2f).coerceAtLeast(2f)
            canvasView.brushWidth = brushWidth
        })
        rowTwo.addView(makeButton("SIZE+") {
            brushWidth = (brushWidth + 2f).coerceAtMost(24f)
            canvasView.brushWidth = brushWidth
        })
        rowTwo.addView(makeButton("HIDE/SHOW") {
            drawingsVisible = !drawingsVisible
            if (!drawingsVisible) {
                drawingEnabled = false
                updateCanvasTouch()
            }
            canvasView.visibility = if (drawingsVisible) View.VISIBLE else View.INVISIBLE
        })
        rowTwo.addView(makeButton("CLOSE") { stopSelf() })
        toolbar.addView(rowOne)
        toolbar.addView(rowTwo)

        toolbarParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 70 }
        wm.addView(toolbar, toolbarParams)

        toolbar.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX; downY = e.rawY
                        startX = toolbarParams.x; startY = toolbarParams.y
                        return false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) {
                            toolbarParams.x = startX + dx.toInt()
                            toolbarParams.y = startY + dy.toInt()
                            wm.updateViewLayout(toolbar, toolbarParams)
                            return true
                        }
                    }
                }
                return false
            }
        })
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 9f
        minWidth = 0
        minimumWidth = 0
        setPadding(5, 1, 5, 1)
        setTextColor(0xFFF4F7FF.toInt())
        setOnClickListener { action() }
    }

    private fun updateCanvasTouch() {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            if (drawingEnabled) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        canvasParams.flags = flags
        wm.updateViewLayout(canvasView, canvasParams)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        if (::canvasView.isInitialized) wm.removeView(canvasView)
        if (::toolbar.isInitialized) wm.removeView(toolbar)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private enum class DrawMode { PEN, LINE, CIRCLE, RECT, ARROW }

    private inner class DrawingView : View(this@OverlayService) {
        private data class Drawing(val path: Path, val color: Int, val width: Float)
        private val drawings = mutableListOf<Drawing>()
        private var activePath: Path? = null
        private var startX = 0f
        private var startY = 0f
        var color: Int = currentColor
        var brushWidth: Float = 7f
        var mode: DrawMode = DrawMode.PEN

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawings.forEach { drawItem(canvas, it.path, it.color, it.width) }
            activePath?.let { drawItem(canvas, it, color, brushWidth) }
        }

        private fun drawItem(canvas: Canvas, path: Path, itemColor: Int, width: Float) {
            paint.color = itemColor
            paint.strokeWidth = width
            canvas.drawPath(path, paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    activePath = Path().apply { moveTo(startX, startY) }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (mode == DrawMode.PEN) {
                        activePath?.lineTo(event.x, event.y)
                    } else {
                        activePath = makeShape(event.x, event.y)
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (mode != DrawMode.PEN) activePath = makeShape(event.x, event.y)
                    activePath?.let { drawings.add(Drawing(it, color, brushWidth)) }
                    activePath = null
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    activePath = null
                    invalidate()
                    return true
                }
            }
            return true
        }

        private fun makeShape(endX: Float, endY: Float): Path {
            val left = minOf(startX, endX)
            val right = maxOf(startX, endX)
            val top = minOf(startY, endY)
            val bottom = maxOf(startY, endY)
            return Path().apply {
                when (mode) {
                    DrawMode.PEN -> {
                        moveTo(startX, startY)
                        lineTo(endX, endY)
                    }
                    DrawMode.LINE -> {
                        moveTo(startX, startY)
                        lineTo(endX, endY)
                    }
                    DrawMode.RECT -> addRect(left, top, right, bottom, Path.Direction.CW)
                    DrawMode.CIRCLE -> addOval(left, top, right, bottom, Path.Direction.CW)
                    DrawMode.ARROW -> {
                        moveTo(startX, startY)
                        lineTo(endX, endY)
                        val angle = kotlin.math.atan2((endY - startY).toDouble(), (endX - startX).toDouble())
                        val head = 25f + brushWidth
                        val a1 = angle + Math.PI * 0.82
                        val a2 = angle - Math.PI * 0.82
                        lineTo(endX + head * kotlin.math.cos(a1).toFloat(), endY + head * kotlin.math.sin(a1).toFloat())
                        moveTo(endX, endY)
                        lineTo(endX + head * kotlin.math.cos(a2).toFloat(), endY + head * kotlin.math.sin(a2).toFloat())
                    }
                }
            }
        }

        fun undo() {
            if (drawings.isNotEmpty()) drawings.removeAt(drawings.lastIndex)
            invalidate()
        }
        fun clear() {
            drawings.clear()
            activePath = null
            invalidate()
        }
    }
}

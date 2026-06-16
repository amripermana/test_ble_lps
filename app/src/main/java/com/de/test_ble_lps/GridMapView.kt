package com.de.test_ble_lps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Toast
import kotlin.math.ceil
import kotlin.math.floor

class GridMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density: Float = resources.displayMetrics.density

    private var scale: Float = 100f * density
    private var panX: Float = 0f
    private var panY: Float = 0f

    private var currentX: Float = 0f
    private var currentY: Float = 0f
    private var hasFix: Boolean = false
    private var history: List<Pair<Float, Float>> = emptyList()
    private var showTooltip: Boolean = false

    private val minScale: Float = 20f * density
    private val maxScale: Float = 1000f * density
    private val dotRadius: Float = 6f * density
    private val hitRadius: Float = 20f * density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.LTGRAY
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }

    private val originPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.DKGRAY
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    private val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 180, 180, 180)
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }

    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.FILL
    }

    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 0, 120, 255)
        strokeWidth = 2f * density
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private val trackDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(100, 0, 120, 255)
        style = Paint.Style.FILL
    }

    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.DKGRAY
        textSize = 11f * density
        textAlign = Paint.Align.CENTER
    }

    private val tooltipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 30, 30, 30)
        style = Paint.Style.FILL
    }

    private val tooltipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
    }

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            panX -= distanceX
            panY -= distanceY
            showTooltip = false
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (hasFix) {
                val sx = panX + currentX * scale
                val sy = panY + currentY * scale
                val dx = e.x - sx
                val dy = e.y - sy
                if (dx * dx + dy * dy <= hitRadius * hitRadius) {
                    showTooltip = !showTooltip
                    invalidate()
                    return true
                }
            }
            showTooltip = false
            invalidate()
            return true
        }
    })

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor
            val newScale = (scale * factor).coerceIn(minScale, maxScale)
            val realFactor = newScale / scale
            if (realFactor == 1f) return true

            val focusX = detector.focusX
            val focusY = detector.focusY
            val wx = (focusX - panX) / scale
            val wy = (focusY - panY) / scale
            scale = newScale
            panX = focusX - wx * scale
            panY = focusY - wy * scale
            showTooltip = false
            invalidate()
            return true
        }
    })

    fun setCoordinate(cx: Float, cy: Float, hist: List<Pair<Float, Float>>) {
        this.currentX = cx
        this.currentY = cy
        this.hasFix = true
        this.history = hist
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) {
            handled = gestureDetector.onTouchEvent(event) || handled
        }
        return handled || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val xMin = (-panX) / scale
        val xMax = (width - panX) / scale
        val yMin = (-panY) / scale
        val yMax = (height - panY) / scale

        if (scale >= 160f * density) {
            val minorStart = floor(xMin * 2f) / 2f
            val minorEnd = ceil(xMax * 2f) / 2f
            var mx = minorStart
            while (mx <= minorEnd) {
                if (mx.toInt().toFloat() != mx) {
                    val px = panX + mx * scale
                    canvas.drawLine(px, 0f, px, height.toFloat(), minorPaint)
                }
                mx += 0.5f
            }
            val myStart = floor(yMin * 2f) / 2f
            val myEnd = ceil(yMax * 2f) / 2f
            var my = myStart
            while (my <= myEnd) {
                if (my.toInt().toFloat() != my) {
                    val py = panY + my * scale
                    canvas.drawLine(0f, py, width.toFloat(), py, minorPaint)
                }
                my += 0.5f
            }
        }

        val intXStart = floor(xMin).toInt()
        val intXEnd = ceil(xMax).toInt()
        for (i in intXStart..intXEnd) {
            val px = panX + i * scale
            canvas.drawLine(px, 0f, px, height.toFloat(), gridPaint)
            if (i != 0 && px in 0f..width.toFloat()) {
                val label = i.toString()
                val textY = (panY).coerceIn(axisLabelPaint.textSize + 2f, height.toFloat() - 2f)
                canvas.drawText(label, px, textY.coerceAtLeast(axisLabelPaint.textSize + 2f), axisLabelPaint)
            }
        }
        val intYStart = floor(yMin).toInt()
        val intYEnd = ceil(yMax).toInt()
        for (i in intYStart..intYEnd) {
            val py = panY + i * scale
            canvas.drawLine(0f, py, width.toFloat(), py, gridPaint)
            if (i != 0 && py in 0f..height.toFloat()) {
                val label = i.toString()
                val textX = (panX).coerceIn(0f, width.toFloat() - axisLabelPaint.measureText(label) / 2f)
                canvas.drawText(label, textX.coerceAtLeast(axisLabelPaint.measureText(label) / 2f), py + axisLabelPaint.textSize / 3f, axisLabelPaint)
            }
        }

        val originScreenX = panX
        val originScreenY = panY
        if (originScreenX in 0f..width.toFloat()) {
            canvas.drawLine(originScreenX, 0f, originScreenX, height.toFloat(), originPaint)
        }
        if (originScreenY in 0f..height.toFloat()) {
            canvas.drawLine(0f, originScreenY, width.toFloat(), originScreenY, originPaint)
        }

        if (history.size >= 2) {
            for (i in 0 until history.size - 1) {
                val (hx1, hy1) = history[i]
                val (hx2, hy2) = history[i + 1]
                canvas.drawLine(
                    panX + hx1 * scale, panY + hy1 * scale,
                    panX + hx2 * scale, panY + hy2 * scale,
                    trackPaint
                )
            }
            for ((hx, hy) in history) {
                canvas.drawCircle(panX + hx * scale, panY + hy * scale, 3f * density, trackDotPaint)
            }
        }

        if (hasFix) {
            val sx = panX + currentX * scale
            val sy = panY + currentY * scale
            canvas.drawCircle(sx, sy, dotRadius, dotFillPaint)
            canvas.drawCircle(sx, sy, dotRadius, dotStrokePaint)

            if (showTooltip) {
                val text = String.format("(%.2f, %.2f)", currentX, currentY)
                val textW = tooltipTextPaint.measureText(text)
                val padX = 8f * density
                val padY = 6f * density
                val bgRect = RectF(
                    sx - textW / 2f - padX,
                    sy - dotRadius - tooltipTextPaint.textSize - padY * 2f,
                    sx + textW / 2f + padX,
                    sy - dotRadius
                )
                canvas.drawRoundRect(bgRect, 6f * density, 6f * density, tooltipPaint)
                canvas.drawText(
                    text,
                    sx,
                    sy - dotRadius - padY,
                    tooltipTextPaint
                )
            }
        }
    }
}

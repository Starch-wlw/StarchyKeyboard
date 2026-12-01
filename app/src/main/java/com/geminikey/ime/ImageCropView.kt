package com.geminikey.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Monochrome image viewer with drag-to-highlight selection box,
 * corner resize handles, and box repositioning.
 */
class ImageCropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private enum class DragMode {
        NONE,
        DRAW,
        MOVE,
        TOP_LEFT,
        TOP_RIGHT,
        BOTTOM_LEFT,
        BOTTOM_RIGHT
    }

    var onSelectionChanged: ((Boolean) -> Unit)? = null
    var onSelectionFinished: (() -> Unit)? = null

    private var bitmap: Bitmap? = null
    private val imageDisplayRect = RectF()
    private val selectionRect = RectF()
    private var hasSelection = false
    private var dragMode = DragMode.NONE

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f

    private val density = resources.displayMetrics.density
    private val hitRadiusPx = 26f * density
    private val minSelectionPx = 16f * density
    private val cornerArmPx = 16f * density

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint().apply {
        color = 0x88000000.toInt()
        style = Paint.Style.FILL
    }
    private val outerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.SQUARE
    }

    fun setImageBitmap(newBitmap: Bitmap?) {
        bitmap = newBitmap
        hasSelection = false
        selectionRect.setEmpty()
        updateImageDisplayRect()
        onSelectionChanged?.invoke(false)
        invalidate()
    }

    fun clearSelection() {
        hasSelection = false
        selectionRect.setEmpty()
        dragMode = DragMode.NONE
        onSelectionChanged?.invoke(false)
        invalidate()
    }

    fun hasValidSelection(): Boolean =
        hasSelection &&
            selectionRect.width() >= minSelectionPx &&
            selectionRect.height() >= minSelectionPx

    fun getCropRectInBitmap(): Rect? {
        val bmp = bitmap ?: return null
        if (!hasValidSelection() || imageDisplayRect.width() <= 0f || imageDisplayRect.height() <= 0f) {
            return null
        }

        val leftNorm = (selectionRect.left - imageDisplayRect.left) / imageDisplayRect.width()
        val topNorm = (selectionRect.top - imageDisplayRect.top) / imageDisplayRect.height()
        val rightNorm = (selectionRect.right - imageDisplayRect.left) / imageDisplayRect.width()
        val bottomNorm = (selectionRect.bottom - imageDisplayRect.top) / imageDisplayRect.height()

        val l = (leftNorm * bmp.width).roundToInt().coerceIn(0, bmp.width)
        val t = (topNorm * bmp.height).roundToInt().coerceIn(0, bmp.height)
        val r = (rightNorm * bmp.width).roundToInt().coerceIn(l, bmp.width)
        val b = (bottomNorm * bmp.height).roundToInt().coerceIn(t, bmp.height)

        return if (r > l && b > t) Rect(l, t, r, b) else null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val prevDisplay = RectF(imageDisplayRect)
        updateImageDisplayRect()

        if (hasSelection && !prevDisplay.isEmpty && !imageDisplayRect.isEmpty) {
            val lNorm = (selectionRect.left - prevDisplay.left) / prevDisplay.width()
            val tNorm = (selectionRect.top - prevDisplay.top) / prevDisplay.height()
            val rNorm = (selectionRect.right - prevDisplay.left) / prevDisplay.width()
            val bNorm = (selectionRect.bottom - prevDisplay.top) / prevDisplay.height()
            selectionRect.set(
                imageDisplayRect.left + lNorm * imageDisplayRect.width(),
                imageDisplayRect.top + tNorm * imageDisplayRect.height(),
                imageDisplayRect.left + rNorm * imageDisplayRect.width(),
                imageDisplayRect.top + bNorm * imageDisplayRect.height()
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (bmp.isRecycled || imageDisplayRect.isEmpty) return

        canvas.drawBitmap(bmp, null, imageDisplayRect, bitmapPaint)

        if (!hasSelection || selectionRect.isEmpty) return

        val w = width.toFloat()
        val h = height.toFloat()

        // Dim outside the highlighted box while keeping inside bright.
        canvas.drawRect(0f, 0f, w, selectionRect.top, dimPaint)
        canvas.drawRect(0f, selectionRect.top, selectionRect.left, selectionRect.bottom, dimPaint)
        canvas.drawRect(selectionRect.right, selectionRect.top, w, selectionRect.bottom, dimPaint)
        canvas.drawRect(0f, selectionRect.bottom, w, h, dimPaint)

        canvas.drawRect(selectionRect, outerStrokePaint)
        canvas.drawRect(selectionRect, borderPaint)

        val l = selectionRect.left
        val t = selectionRect.top
        val r = selectionRect.right
        val b = selectionRect.bottom
        val arm = min(cornerArmPx, min(selectionRect.width(), selectionRect.height()) * 0.45f)

        // Corner L-brackets
        canvas.drawLine(l, t, l + arm, t, cornerPaint)
        canvas.drawLine(l, t, l, t + arm, cornerPaint)

        canvas.drawLine(r - arm, t, r, t, cornerPaint)
        canvas.drawLine(r, t, r, t + arm, cornerPaint)

        canvas.drawLine(l, b - arm, l, b, cornerPaint)
        canvas.drawLine(l, b, l + arm, b, cornerPaint)

        canvas.drawLine(r - arm, b, r, b, cornerPaint)
        canvas.drawLine(r, b - arm, r, b, cornerPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bitmap == null || imageDisplayRect.isEmpty) return false

        val x = event.x.coerceIn(imageDisplayRect.left, imageDisplayRect.right)
        val y = event.y.coerceIn(imageDisplayRect.top, imageDisplayRect.bottom)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                lastX = x
                lastY = y
                dragMode = resolveDragMode(x, y)
                if (dragMode == DragMode.DRAW) {
                    selectionRect.set(x, y, x, y)
                    hasSelection = true
                    onSelectionChanged?.invoke(false)
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                when (dragMode) {
                    DragMode.DRAW -> {
                        selectionRect.set(
                            min(downX, x),
                            min(downY, y),
                            max(downX, x),
                            max(downY, y)
                        )
                        onSelectionChanged?.invoke(hasValidSelection())
                    }
                    DragMode.MOVE -> {
                        val dx = x - lastX
                        val dy = y - lastY
                        val newLeft = (selectionRect.left + dx).coerceIn(
                            imageDisplayRect.left,
                            max(imageDisplayRect.left, imageDisplayRect.right - selectionRect.width())
                        )
                        val newTop = (selectionRect.top + dy).coerceIn(
                            imageDisplayRect.top,
                            max(imageDisplayRect.top, imageDisplayRect.bottom - selectionRect.height())
                        )
                        selectionRect.offsetTo(newLeft, newTop)
                    }
                    DragMode.TOP_LEFT -> {
                        selectionRect.left = x.coerceIn(
                            imageDisplayRect.left,
                            selectionRect.right - minSelectionPx
                        )
                        selectionRect.top = y.coerceIn(
                            imageDisplayRect.top,
                            selectionRect.bottom - minSelectionPx
                        )
                    }
                    DragMode.TOP_RIGHT -> {
                        selectionRect.right = x.coerceIn(
                            selectionRect.left + minSelectionPx,
                            imageDisplayRect.right
                        )
                        selectionRect.top = y.coerceIn(
                            imageDisplayRect.top,
                            selectionRect.bottom - minSelectionPx
                        )
                    }
                    DragMode.BOTTOM_LEFT -> {
                        selectionRect.left = x.coerceIn(
                            imageDisplayRect.left,
                            selectionRect.right - minSelectionPx
                        )
                        selectionRect.bottom = y.coerceIn(
                            selectionRect.top + minSelectionPx,
                            imageDisplayRect.bottom
                        )
                    }
                    DragMode.BOTTOM_RIGHT -> {
                        selectionRect.right = x.coerceIn(
                            selectionRect.left + minSelectionPx,
                            imageDisplayRect.right
                        )
                        selectionRect.bottom = y.coerceIn(
                            selectionRect.top + minSelectionPx,
                            imageDisplayRect.bottom
                        )
                    }
                    DragMode.NONE -> return false
                }
                lastX = x
                lastY = y
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragMode != DragMode.NONE
                val isActionUp = event.actionMasked == MotionEvent.ACTION_UP
                parent?.requestDisallowInterceptTouchEvent(false)
                dragMode = DragMode.NONE
                if (!hasValidSelection()) {
                    hasSelection = false
                    selectionRect.setEmpty()
                    onSelectionChanged?.invoke(false)
                    invalidate()
                } else {
                    onSelectionChanged?.invoke(true)
                    invalidate()
                    if (isActionUp && wasDragging) {
                        onSelectionFinished?.invoke()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun resolveDragMode(x: Float, y: Float): DragMode {
        if (!hasSelection || selectionRect.isEmpty) return DragMode.DRAW

        val corners = listOf(
            DragMode.TOP_LEFT to hypot(x - selectionRect.left, y - selectionRect.top),
            DragMode.TOP_RIGHT to hypot(x - selectionRect.right, y - selectionRect.top),
            DragMode.BOTTOM_LEFT to hypot(x - selectionRect.left, y - selectionRect.bottom),
            DragMode.BOTTOM_RIGHT to hypot(x - selectionRect.right, y - selectionRect.bottom)
        )
        val closest = corners.minByOrNull { it.second }
        if (closest != null && closest.second <= hitRadiusPx) {
            return closest.first
        }

        if (selectionRect.contains(x, y)) {
            return DragMode.MOVE
        }
        return DragMode.DRAW
    }

    private fun updateImageDisplayRect() {
        val bmp = bitmap
        if (bmp == null || bmp.isRecycled || width <= 0 || height <= 0) {
            imageDisplayRect.setEmpty()
            return
        }
        val vw = (width - paddingLeft - paddingRight).toFloat()
        val vh = (height - paddingTop - paddingBottom).toFloat()
        if (vw <= 0f || vh <= 0f) {
            imageDisplayRect.setEmpty()
            return
        }
        val scale = min(vw / bmp.width.toFloat(), vh / bmp.height.toFloat())
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = paddingLeft + (vw - dw) / 2f
        val top = paddingTop + (vh - dh) / 2f
        imageDisplayRect.set(left, top, left + dw, top + dh)
    }
}

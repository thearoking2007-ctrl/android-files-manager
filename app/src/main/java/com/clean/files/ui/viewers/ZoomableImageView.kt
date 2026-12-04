package com.clean.files.ui.viewers

import android.content.Context
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val imageMatrixState = Matrix()
    private val matrixValues = FloatArray(9)

    private val minScale = 1.0f
    private val maxScale = 5.0f
    var currentScale = 1.0f
        private set

    private val lastTouch = PointF()
    private val startTouch = PointF()

    private var scaleDetector: ScaleGestureDetector? = null
    private var gestureDetector: GestureDetector? = null

    var onSingleTap: (() -> Unit)? = null

    init {
        scaleType = ScaleType.MATRIX
        setupGestures()
    }

    private fun setupGestures() {
        scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val scaleFactor = detector.scaleFactor
                val targetScale = (currentScale * scaleFactor).coerceIn(minScale, maxScale)
                val actualFactor = targetScale / currentScale
                currentScale = targetScale

                imageMatrixState.postScale(actualFactor, actualFactor, detector.focusX, detector.focusY)
                checkMatrixBounds()
                imageMatrix = imageMatrixState
                return true
            }
        })

        gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (currentScale > 1.2f) {
                    resetZoom()
                } else {
                    val targetScale = 2.5f
                    val factor = targetScale / currentScale
                    currentScale = targetScale
                    imageMatrixState.postScale(factor, factor, e.x, e.y)
                    checkMatrixBounds()
                    imageMatrix = imageMatrixState
                }
                return true
            }
        })
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitImageToCenter()
    }

    fun resetZoom() {
        currentScale = 1.0f
        fitImageToCenter()
    }

    private fun fitImageToCenter() {
        val d = drawable ?: return
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0 || viewHeight <= 0) return

        val dWidth = d.intrinsicWidth.toFloat()
        val dHeight = d.intrinsicHeight.toFloat()
        if (dWidth <= 0 || dHeight <= 0) return

        val scale = (viewWidth / dWidth).coerceAtMost(viewHeight / dHeight)
        val dx = (viewWidth - dWidth * scale) / 2f
        val dy = (viewHeight - dHeight * scale) / 2f

        imageMatrixState.reset()
        imageMatrixState.postScale(scale, scale)
        imageMatrixState.postTranslate(dx, dy)
        currentScale = 1.0f
        imageMatrix = imageMatrixState
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector?.onTouchEvent(event)
        gestureDetector?.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouch.set(event.x, event.y)
                startTouch.set(event.x, event.y)
                if (currentScale > 1.01f) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (currentScale > 1.01f) {
                    val dx = event.x - lastTouch.x
                    val dy = event.y - lastTouch.y
                    imageMatrixState.postTranslate(dx, dy)
                    checkMatrixBounds()
                    imageMatrix = imageMatrixState
                    lastTouch.set(event.x, event.y)
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (currentScale < 1.01f) {
                    resetZoom()
                }
            }
        }
        return true
    }

    private fun checkMatrixBounds() {
        val d = drawable ?: return
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0 || viewHeight <= 0) return

        val rect = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        imageMatrixState.mapRect(rect)

        var deltaX = 0f
        var deltaY = 0f

        if (rect.width() <= viewWidth) {
            deltaX = (viewWidth - rect.width()) / 2f - rect.left
        } else if (rect.left > 0) {
            deltaX = -rect.left
        } else if (rect.right < viewWidth) {
            deltaX = viewWidth - rect.right
        }

        if (rect.height() <= viewHeight) {
            deltaY = (viewHeight - rect.height()) / 2f - rect.top
        } else if (rect.top > 0) {
            deltaY = -rect.top
        } else if (rect.bottom < viewHeight) {
            deltaY = viewHeight - rect.bottom
        }

        imageMatrixState.postTranslate(deltaX, deltaY)
    }

    override fun setImageDrawable(drawable: android.graphics.drawable.Drawable?) {
        super.setImageDrawable(drawable)
        fitImageToCenter()
    }
}

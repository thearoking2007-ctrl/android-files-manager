package com.clean.files.core.utils

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlin.math.max
import kotlin.math.min

/**
 * Universal Drag-to-Select and Auto-Scroll Engine for RecyclerView.
 * Replicates the Google Photos / Samsung Gallery drag selection gesture:
 * - User holds an item to start selection
 * - Drags finger without lifting to select a continuous range of items across rows and columns
 * - Expanding or contracting selection as the finger moves
 * - Auto-scrolls smoothly when finger reaches top or bottom threshold
 * - Disallows parent touch interception (ViewPager2, SwipeRefreshLayout)
 */
class DragSelectTouchListener(
    private val onSelectRange: (fromPosition: Int, toPosition: Int, isSelected: Boolean) -> Unit,
    private val onDragSelectionEnded: () -> Unit = {}
) : RecyclerView.OnItemTouchListener {

    private var recyclerView: RecyclerView? = null
    private var parentSwipeRefresh: SwipeRefreshLayout? = null
    private var isActive = false
    private var startPosition = RecyclerView.NO_POSITION
    private var lastPosition = RecyclerView.NO_POSITION

    // Auto-scroll variables
    private val handler = Handler(Looper.getMainLooper())
    private var scrollSpeed = 0
    private var isAutoScrolling = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            val rv = recyclerView ?: return
            if (isActive && isAutoScrolling && scrollSpeed != 0) {
                rv.scrollBy(0, scrollSpeed)
                // Use clamped coordinates so findChildViewUnder reliably hits newly scrolled items
                val clampedY = lastTouchY.coerceIn(20f, (rv.height - 20).toFloat().coerceAtLeast(20f))
                updateSelectionAtPoint(lastTouchX, clampedY)
                handler.postDelayed(this, 16) // ~60fps smooth scrolling
            }
        }
    }

    /**
     * Attach this listener to the target RecyclerView.
     */
    fun attachToRecyclerView(rv: RecyclerView) {
        this.recyclerView = rv
        rv.addOnItemTouchListener(this)

        var p = rv.parent
        while (p != null) {
            if (p is SwipeRefreshLayout) {
                parentSwipeRefresh = p
                break
            }
            p = p.parent
        }
    }

    /**
     * Trigger drag-selection mode starting from a specific adapter position.
     * Called from inside an item's onLongClick listener.
     */
    fun startDragSelection(position: Int) {
        if (position == RecyclerView.NO_POSITION) return
        isActive = true
        startPosition = position
        lastPosition = position

        disallowParentIntercept(true)
        parentSwipeRefresh?.isEnabled = false

        onSelectRange(startPosition, startPosition, true)
    }

    fun isDragging(): Boolean = isActive

    private fun disallowParentIntercept(disallow: Boolean) {
        var p = recyclerView?.parent
        while (p != null) {
            p.requestDisallowInterceptTouchEvent(disallow)
            p = p.parent
        }
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (!isActive) return false

        disallowParentIntercept(true)

        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                handleMove(rv, e)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                reset()
                return false
            }
        }
        return true
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        if (!isActive) return

        disallowParentIntercept(true)

        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                handleMove(rv, e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                reset()
            }
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        // Ignored - DragSelectTouchListener manages intercept disallow
    }

    private fun handleMove(rv: RecyclerView, e: MotionEvent) {
        lastTouchX = e.x
        lastTouchY = e.y

        updateSelectionAtPoint(e.x, e.y)
        checkAutoScroll(rv, e.y)
    }

    private fun findChildUnderWithFallback(rv: RecyclerView, x: Float, y: Float): View? {
        val child = rv.findChildViewUnder(x, y)
        if (child != null) return child

        // Fallbacks for gaps and grid divider margins
        val offsets = floatArrayOf(-12f, 12f, -24f, 24f)
        for (dx in offsets) {
            val c = rv.findChildViewUnder(x + dx, y)
            if (c != null) return c
        }
        for (dy in offsets) {
            val c = rv.findChildViewUnder(x, y + dy)
            if (c != null) return c
        }
        return null
    }

    private fun updateSelectionAtPoint(x: Float, y: Float) {
        val rv = recyclerView ?: return
        val child = findChildUnderWithFallback(rv, x, y) ?: return
        val currentPosition = rv.getChildAdapterPosition(child)

        if (currentPosition == RecyclerView.NO_POSITION || currentPosition == lastPosition) return

        val prevMin = min(startPosition, lastPosition)
        val prevMax = max(startPosition, lastPosition)
        val newMin = min(startPosition, currentPosition)
        val newMax = max(startPosition, currentPosition)

        // Select items newly entered into the range
        if (newMin < prevMin) {
            onSelectRange(newMin, prevMin - 1, true)
        }
        if (newMax > prevMax) {
            onSelectRange(prevMax + 1, newMax, true)
        }

        // Deselect items that were moved out of the range (shrinking/contracting drag)
        if (newMin > prevMin) {
            onSelectRange(prevMin, newMin - 1, false)
        }
        if (newMax < prevMax) {
            onSelectRange(newMax + 1, prevMax, false)
        }

        lastPosition = currentPosition
    }

    private fun checkAutoScroll(rv: RecyclerView, y: Float) {
        val height = rv.height
        if (height <= 0) return

        val topThreshold = (height * 0.18f).coerceAtMost(240f)
        val bottomThreshold = height - topThreshold

        if (y < topThreshold) {
            // Dragging near top edge -> scroll up
            val factor = ((topThreshold - y) / topThreshold).coerceIn(0f, 1.5f)
            scrollSpeed = -((factor * 35) + 10).toInt()
            startAutoScroll()
        } else if (y > bottomThreshold) {
            // Dragging near bottom edge -> scroll down
            val factor = ((y - bottomThreshold) / topThreshold).coerceIn(0f, 1.5f)
            scrollSpeed = ((factor * 35) + 10).toInt()
            startAutoScroll()
        } else {
            // Within middle zone -> stop scrolling
            stopAutoScroll()
        }
    }

    private fun startAutoScroll() {
        if (!isAutoScrolling) {
            isAutoScrolling = true
            handler.post(autoScrollRunnable)
        }
    }

    private fun stopAutoScroll() {
        isAutoScrolling = false
        handler.removeCallbacks(autoScrollRunnable)
    }

    private fun reset() {
        isActive = false
        stopAutoScroll()
        disallowParentIntercept(false)
        parentSwipeRefresh?.isEnabled = true
        startPosition = RecyclerView.NO_POSITION
        lastPosition = RecyclerView.NO_POSITION
        onDragSelectionEnded()
    }
}

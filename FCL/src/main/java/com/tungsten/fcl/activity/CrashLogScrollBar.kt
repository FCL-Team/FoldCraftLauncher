package com.tungsten.fcl.activity

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

/** 日志列表的可拖动滚动条：按首个可见行比例跳转位置。 */
class CrashLogScrollBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var recyclerView: RecyclerView? = null
    private var layoutManager: LinearLayoutManager? = null

    private val density = resources.displayMetrics.density
    private val minThumbHeight = 36f * density
    private val thumbWidth = 4f * density
    private val thumbDraggingWidth = 7f * density
    private val thumbMarginEnd = 3f * density

    private var thumbTop = 0f
    private var thumbHeight = 0f
    private var dragging = false
    private var grabOffset = 0f
    private var lastTarget = RecyclerView.NO_POSITION

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 128, 128, 128)
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            invalidate()
        }

        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            invalidate()
        }
    }

    fun attach(list: RecyclerView) {
        detach()
        recyclerView = list
        layoutManager = list.layoutManager as? LinearLayoutManager
        list.addOnScrollListener(scrollListener)
    }

    private fun detach() {
        recyclerView?.removeOnScrollListener(scrollListener)
        recyclerView = null
        layoutManager = null
        lastTarget = RecyclerView.NO_POSITION
    }

    override fun onDetachedFromWindow() {
        detach()
        super.onDetachedFromWindow()
    }

    private fun updateThumb() {
        val lm = layoutManager
        if (lm == null || height <= 0) {
            thumbHeight = 0f
            return
        }
        val total = lm.itemCount
        val first = lm.findFirstVisibleItemPosition()
        val last = lm.findLastVisibleItemPosition()
        if (total <= 0 || first == RecyclerView.NO_POSITION || last == RecyclerView.NO_POSITION) {
            thumbHeight = 0f
            return
        }
        val visible = (last - first + 1).coerceAtLeast(1)
        if (visible >= total) {
            thumbHeight = 0f
            return
        }
        val track = height.toFloat()
        thumbHeight = (track * visible / total).coerceAtLeast(minThumbHeight).coerceAtMost(track)
        val maxFirst = (total - visible).coerceAtLeast(1)
        val fraction = (first.toFloat() / maxFirst).coerceIn(0f, 1f)
        thumbTop = (track - thumbHeight) * fraction
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!dragging) updateThumb()
        if (thumbHeight <= 0f || height <= 0) return
        val widthNow = if (dragging) thumbDraggingWidth else thumbWidth
        val left = width - widthNow - thumbMarginEnd
        val radius = widthNow / 2f
        paint.color = if (dragging) {
            Color.argb(190, 128, 128, 128)
        } else {
            Color.argb(120, 128, 128, 128)
        }
        canvas.drawRoundRect(left, thumbTop, left + widthNow, thumbTop + thumbHeight, radius, radius, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (layoutManager == null || height <= 0) return false
        if (!dragging) updateThumb()
        if (thumbHeight <= 0f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                lastTarget = RecyclerView.NO_POSITION
                val y = event.y
                grabOffset = if (y in thumbTop..(thumbTop + thumbHeight)) {
                    y - thumbTop
                } else {
                    thumbHeight / 2f
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                moveThumbTo(y - grabOffset)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                moveThumbTo(event.y - grabOffset)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                lastTarget = RecyclerView.NO_POSITION
                parent?.requestDisallowInterceptTouchEvent(false)
                updateThumb()
                performClick()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun moveThumbTo(top: Float) {
        val lm = layoutManager ?: return
        val total = lm.itemCount
        if (total <= 0 || thumbHeight <= 0f) return
        val maxTop = (height - thumbHeight).coerceAtLeast(1f)
        thumbTop = top.coerceIn(0f, maxTop)
        val fraction = thumbTop / maxTop
        val first = lm.findFirstVisibleItemPosition().coerceAtLeast(0)
        val last = lm.findLastVisibleItemPosition().coerceAtLeast(first)
        val visible = (last - first + 1).coerceAtLeast(1)
        val maxFirst = (total - visible).coerceAtLeast(1)
        val target = (fraction * maxFirst).roundToInt().coerceIn(0, total - 1)
        if (target != lastTarget) {
            lastTarget = target
            lm.scrollToPositionWithOffset(target, 0)
        }
        invalidate()
    }
}

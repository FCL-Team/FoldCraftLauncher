package com.tungsten.fcl.control.view

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.tungsten.fcl.R
import com.tungsten.fcl.databinding.ItemLogLineBinding
import com.tungsten.fcllibrary.component.theme.ThemeEngine

/**
 * 以行为单位显示最近的日志，日志线程只写缓冲，UI 线程按固定间隔批量刷新列表。
 */
class LogWindow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    private val autoTint: Boolean = context.obtainStyledAttributes(attrs, R.styleable.LogWindow).let { typedArray ->
        try {
            typedArray.getBoolean(R.styleable.LogWindow_auto_log_tint, false)
        } finally {
            typedArray.recycle()
        }
    }

    private val logAdapter = LogLineAdapter()
    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { flush() }
    private val themeListener = Runnable { applyTextColor() }
    private val lock = Any()

    /** 完整的日志行，数量不超过 [MAX_LINES] */
    private val lines = ArrayDeque<LogLine>()

    /** 尚未收到换行符的当前行 */
    private val partialLine = StringBuilder()
    private var partialLineId = 0L
    private var nextLineId = 0L
    private var refreshScheduled = false
    private var ready = false
    /** 本次刷新已请求贴底，待下一次布局结束后检查是否仍有内容在视口外 */
    private var checkTailAfterLayout = false

    @Volatile
    private var active = false

    init {
        layoutManager = LinearLayoutManager(context)
        itemAnimator = null
        setHasFixedSize(true)
        adapter = logAdapter
        active = isShown
        ready = true
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (ready) {
            setActive(isShown)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (autoTint) {
            ThemeEngine.registerEvent(this, themeListener)
        }
        if (ready) {
            setActive(isShown)
        }
    }

    override fun onDetachedFromWindow() {
        if (autoTint) {
            ThemeEngine.unregisterEvent(this)
        }
        if (ready) {
            checkTailAfterLayout = false
            setActive(false)
        }
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (checkTailAfterLayout) {
            checkTailAfterLayout = false
            if (canScrollVertically(1)) {
                scrollToTail()
            }
        }
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        // 用户主动滚动后取消本次跟随
        if (dy != 0) {
            checkTailAfterLayout = false
        }
    }

    fun appendLog(log: String?) {
        if (log.isNullOrEmpty() || !active) {
            return
        }
        synchronized(lock) {
            if (!active) {
                return
            }
            appendTextLocked(log)
            if (!refreshScheduled) {
                refreshScheduled = true
                refreshHandler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS)
            }
        }
    }

    fun cleanLog() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            refreshHandler.post { cleanLog() }
            return
        }
        refreshHandler.removeCallbacks(refreshRunnable)
        checkTailAfterLayout = false
        synchronized(lock) {
            clearBufferLocked()
        }
        logAdapter.submitList(emptyList())
    }

    private fun setActive(visible: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            refreshHandler.post { setActive(visible) }
            return
        }
        if (active == visible) {
            return
        }
        active = visible
        if (!visible) {
            cleanLog()
        }
    }

    private fun appendTextLocked(text: String) {
        for (ch in text) {
            if (ch == '\n') {
                finishLineLocked()
            } else if (ch != '\r' && partialLine.length < MAX_LINE_CHARS) {
                partialLine.append(ch)
            }
        }
    }

    private fun finishLineLocked() {
        lines.addLast(LogLine(partialLineId, partialLine.toString()))
        partialLine.setLength(0)
        partialLineId = ++nextLineId
        while (lines.size > MAX_LINES) {
            lines.removeFirst()
        }
    }

    private fun clearBufferLocked() {
        refreshScheduled = false
        lines.clear()
        partialLine.setLength(0)
        partialLineId = ++nextLineId
    }

    private fun flush() {
        val snapshot = synchronized(lock) {
            if (!active) {
                clearBufferLocked()
                return@synchronized null
            }
            refreshScheduled = false
            buildSnapshotLocked()
        } ?: return

        val follow = !canScrollVertically(1)
        logAdapter.submitList(snapshot) {
            if (follow && snapshot.isNotEmpty() && !canScrollVertically(1)) {
                checkTailAfterLayout = true
                scrollToPosition(snapshot.size - 1)
            }
        }
    }

    private fun applyTextColor() {
        val color = ThemeEngine.theme.value?.autoTint ?: Color.BLACK
        logAdapter.textColor = color
        for (index in 0 until childCount) {
            (getChildAt(index) as? TextView)?.setTextColor(color)
        }
    }

    private fun scrollToTail() {
        val position = logAdapter.itemCount - 1
        if (position < 0) {
            return
        }
        val lastChild = findViewHolderForAdapterPosition(position)?.itemView
        val viewportHeight = height - paddingTop - paddingBottom
        if (lastChild != null && lastChild.height > viewportHeight) {
            // 高于视口的行会被 scrollToPosition 顶部对齐，改为底部对齐以显示尾行
            (layoutManager as LinearLayoutManager).scrollToPositionWithOffset(
                position,
                viewportHeight - lastChild.height
            )
        } else {
            scrollToPosition(position)
        }
    }

    private fun buildSnapshotLocked(): List<LogLine> {
        val snapshot = ArrayList<LogLine>(lines.size + 1)
        snapshot.addAll(lines)
        if (partialLine.isNotEmpty()) {
            snapshot.add(LogLine(partialLineId, partialLine.toString()))
        }
        while (snapshot.size > MAX_LINES) {
            snapshot.removeAt(0)
        }
        return snapshot
    }

    private companion object {
        const val REFRESH_INTERVAL_MS = 100L
        const val MAX_LINES = 100
        const val MAX_LINE_CHARS = 2048
    }
}

private class LogLineAdapter :
    ListAdapter<LogLine, LogLineAdapter.ViewHolder>(DIFF) {

    var textColor: Int = Color.BLACK

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemLogLineBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.binding.root.text = getItem(position).text
        holder.binding.root.setTextColor(textColor)
    }

    class ViewHolder(val binding: ItemLogLineBinding) : RecyclerView.ViewHolder(binding.root)

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<LogLine>() {
            override fun areItemsTheSame(oldItem: LogLine, newItem: LogLine): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: LogLine, newItem: LogLine): Boolean =
                oldItem == newItem
        }
    }
}

private data class LogLine(val id: Long, val text: String)

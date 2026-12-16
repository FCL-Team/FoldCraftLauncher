package com.tungsten.fcl.activity

import com.tungsten.fcllibrary.util.findFatalErrorLogPath
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * 崩溃日志随机访问行源：流式建索引、按需读行，超长行按 UTF-8 边界切段。
 */
class CrashLogSource private constructor(
    private val channel: FileChannel,
    private var mapped: ByteBuffer?,
    private val offsets: LongArray,
    val fabricError: String?,
    val fatalErrorLogPath: String?
) : Closeable {

    val lineCount: Int
        get() = offsets.size - 1

    private val cache = object : LinkedHashMap<Int, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?): Boolean =
            size > CACHE_SIZE
    }

    /** 读取指定展示行，带 LRU 缓存。 */
    fun lineAt(position: Int): String {
        if (position !in 0 until lineCount) return ""
        synchronized(cache) {
            cache[position]?.let { return it }
        }
        val start = offsets[position]
        val length = (offsets[position + 1] - start).toInt()
        val bytes = ByteArray(length)
        val read = readBytes(start, bytes)
        var end = read
        while (end > 0 && (bytes[end - 1] == '\n'.code.toByte() || bytes[end - 1] == '\r'.code.toByte())) {
            end--
        }
        val text = String(bytes, 0, end, Charsets.UTF_8)
        synchronized(cache) {
            cache[position] = text
        }
        return text
    }

    private fun readBytes(start: Long, dst: ByteArray): Int {
        val map = mapped
        if (map != null) {
            val duplicate = map.duplicate()
            duplicate.position(start.toInt())
            duplicate.get(dst)
            return dst.size
        }
        // 超过 2GB 的文件回退到 FileChannel 读取
        val buffer = ByteBuffer.wrap(dst)
        var read = 0
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer, start + read)
            if (n <= 0) break
            read += n
        }
        return read
    }

    override fun close() {
        mapped = null
        runCatching { channel.close() }
        synchronized(cache) { cache.clear() }
    }

    /** 可增长的 long 数组，避免行偏移装箱。 */
    private class LongArrayBuilder(initialCapacity: Int) {
        private var values = LongArray(initialCapacity)
        var size = 0
            private set

        fun add(value: Long) {
            if (size == values.size) {
                values = values.copyOf(values.size * 2)
            }
            values[size++] = value
        }

        fun toArray(): LongArray = values.copyOf(size)
    }

    /** 流式提取 Fabric 报错区块，支持标记跨段。 */
    private class FabricErrorScanner {
        private val capture = StringBuilder()
        private var carrying = false
        private var carry = ""
        private var tail = ""
        private var truncated = false
        private var finished = false
        var result: String? = null
            private set

        fun feed(raw: String) {
            if (finished) return
            if (!carrying) {
                val probe = carry + raw
                val startIndex = probe.indexOf(START_MARKER)
                if (startIndex < 0) {
                    carry = probe.takeLast(START_MARKER.length - 1)
                    return
                }
                carrying = true
                carry = ""
                consume(probe.substring(startIndex + START_MARKER.length))
            } else {
                consume(raw)
            }
        }

        private fun consume(text: String) {
            val probe = tail + text
            val endIndex = probe.indexOf(END_MARKER)
            if (endIndex >= 0) {
                // tail 已追加过，只补结束标记之前的新文本
                if (endIndex > tail.length) {
                    appendCapped(text.substring(0, endIndex - tail.length))
                }
                result = if (truncated) "$capture\n…" else capture.toString()
                finished = true
                return
            }
            appendCapped(text)
            tail = probe.takeLast(END_MARKER.length - 1)
        }

        private fun appendCapped(text: String) {
            if (truncated) return
            val remaining = MAX_FABRIC_ERROR_CHARS - capture.length
            if (text.length <= remaining) {
                capture.append(text)
            } else {
                if (remaining > 0) capture.append(text, 0, remaining)
                truncated = true
            }
        }
    }

    companion object {
        private const val MAX_SEGMENT_BYTES = 1024
        private const val SCAN_BUFFER_SIZE = 64 * 1024
        private const val CACHE_SIZE = 256
        private const val MAX_FABRIC_ERROR_CHARS = 4 * 1024
        private const val START_MARKER =
            "start net.fabricmc.loader.impl.gui.FabricGuiEntry.displayError"
        private const val END_MARKER =
            "end net.fabricmc.loader.impl.gui.FabricGuiEntry.displayError"

        /** 流式扫描日志，建立行偏移索引并提取 Fabric 报错与 hs_err 路径。 */
        @Throws(IOException::class)
        fun load(file: File): CrashLogSource {
            val fileLength = file.length()
            val estimatedLines = (fileLength / 80).coerceIn(64L, 262_144L).toInt()
            val offsets = LongArrayBuilder(estimatedLines)
            offsets.add(0L)
            val fabricScanner = FabricErrorScanner()
            var fatalErrorLogPath: String? = null
            var segmentStart = 0L
            val segmentBuffer = ByteArray(MAX_SEGMENT_BYTES + 8)
            var segmentLength = 0

            fun flushSegment(endOffset: Long) {
                offsets.add(endOffset)
                val raw = String(segmentBuffer, 0, segmentLength, Charsets.UTF_8)
                segmentLength = 0
                fabricScanner.feed(raw)
                if (fatalErrorLogPath == null && raw.contains("hs_err_pid")) {
                    fatalErrorLogPath = findFatalErrorLogPath(raw)
                }
            }

            val newline = '\n'.code.toByte()
            BufferedInputStream(FileInputStream(file)).use { input ->
                val buffer = ByteArray(SCAN_BUFFER_SIZE)
                var pos = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count <= 0) break
                    for (i in 0 until count) {
                        val b = buffer[i]
                        val isCharStart = (b.toInt() and 0xC0) != 0x80
                        // 超长行按 UTF-8 字符边界切段，换行单独成段
                        if (isCharStart && b != newline && pos > segmentStart &&
                            pos - segmentStart >= MAX_SEGMENT_BYTES
                        ) {
                            flushSegment(pos)
                            segmentStart = pos
                        }
                        segmentBuffer[segmentLength++] = b
                        if (b == newline) {
                            flushSegment(pos + 1)
                            segmentStart = pos + 1
                        }
                        pos++
                    }
                }
                if (pos > segmentStart) {
                    flushSegment(pos)
                }
            }

            val channel = FileInputStream(file).channel
            val mapped = if (fileLength in 1..Int.MAX_VALUE.toLong()) {
                runCatching {
                    channel.map(FileChannel.MapMode.READ_ONLY, 0, fileLength)
                }.getOrNull()
            } else {
                null
            }
            return CrashLogSource(
                channel,
                mapped,
                offsets.toArray(),
                fabricScanner.result,
                fatalErrorLogPath
            )
        }
    }
}

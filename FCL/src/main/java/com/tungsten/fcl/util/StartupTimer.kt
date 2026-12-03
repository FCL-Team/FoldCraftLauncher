package com.tungsten.fcl.util

import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.tungsten.fclcore.util.Logging
import java.util.logging.Level

/**
 * 启动耗时打点：以进程创建时刻为基准，记录各阶段距进程启动的时间与距上次打点的间隔。
 * 同时写入 logcat（tag: FCLStartup）与启动器日志文件；
 * 跨线程打点时相邻间隔不具参考价值，应以距进程启动的时间为准。
 */
object StartupTimer {

    const val TAG = "FCLStartup"

    private var last = 0L

    @JvmStatic
    fun mark(tag: String) {
        val now = SystemClock.elapsedRealtime()
        if (last == 0L) last = now
        val total = now - Process.getStartElapsedRealtime()
        val delta = now - last
        last = now
        val message = "[Startup] $tag @${total}ms +${delta}ms"
        Log.i(TAG, message)
        Logging.LOG.log(Level.INFO, message)
    }
}

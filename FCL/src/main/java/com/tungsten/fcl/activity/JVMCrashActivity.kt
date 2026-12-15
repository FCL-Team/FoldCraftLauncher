package com.tungsten.fcl.activity

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mio.util.showErrorDialog
import com.tungsten.fcl.R
import com.tungsten.fcl.databinding.ActivityJvmCrashBinding
import com.tungsten.fcl.databinding.ItemCrashLogLineBinding
import com.tungsten.fclcore.util.Logging
import com.tungsten.fclcore.util.io.FileUtils
import com.tungsten.fcllibrary.component.FCLActivity
import com.tungsten.fcllibrary.component.theme.ThemeEngine
import com.tungsten.fcllibrary.util.shareLogFile
import com.tungsten.fcllibrary.util.uploadLog
import java.io.File
import java.io.IOException
import java.util.logging.Level
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.exitProcess

class JVMCrashActivity : FCLActivity(), View.OnClickListener {
    private var exitCode = 0
    private lateinit var logPath: String
    private lateinit var binding: ActivityJvmCrashBinding
    private var fatalErrorLogPath: String? = null
    private var logSource: CrashLogSource? = null
    private var pendingLoadingIndicator: Runnable? = null

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJvmCrashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        if (!getSharedPreferences("launcher", MODE_PRIVATE).getBoolean("allowScreenshots", false)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        binding.restart.setOnClickListener(this)
        binding.close.setOnClickListener(this)
        binding.upload.setOnClickListener(this)
        binding.share.setOnClickListener(this)
        binding.logList.layoutManager = LinearLayoutManager(this)
        binding.logList.itemAnimator = null
        binding.logList.setHasFixedSize(true)
        binding.logScrollbar.attach(binding.logList)

        // 崩溃页背景跟随 FCL 亮暗设置：windowBackground 只在创建时按进程初始模式解析，
        // :crash 进程冷启动后 applySavedNightMode 才生效，背景不会自动切换，需显式设置并随主题刷新
        ThemeEngine.registerEvent(binding.root) {
            binding.root.setBackgroundColor(resolveWindowBackgroundColor())
        }


        val game = intent.extras!!.getBoolean("isGame")
        exitCode = intent.extras!!.getInt("exitCode")
        logPath = intent.extras!!.getString("logPath").toString()

        binding.title.text =
            if (game) getString(R.string.game_crash_title) + getString(R.string.game_crash_title_add) else getString(
                R.string.jar_executor_crash_title
            )

        loadLog()
    }

    override fun onDestroy() {
        hideLoadingIndicator()
        binding.logList.adapter = null
        logSource?.close()
        logSource = null
        super.onDestroy()
    }

    private fun showLoadingIndicator() {
        val show = Runnable {
            pendingLoadingIndicator = null
            if (!isFinishing && !isDestroyed) {
                binding.logLoading.visibility = View.VISIBLE
            }
        }
        pendingLoadingIndicator = show
        binding.logLoading.postDelayed(show, LOADING_INDICATOR_DELAY_MS)
    }

    private fun hideLoadingIndicator() {
        pendingLoadingIndicator?.let { binding.logLoading.removeCallbacks(it) }
        pendingLoadingIndicator = null
        binding.logLoading.visibility = View.GONE
    }

    /** 解析当前生效主题的窗口背景色，与主界面背景保持一致 */
    private fun resolveWindowBackgroundColor(): Int {
        val outValue = TypedValue()
        if (theme.resolveAttribute(android.R.attr.windowBackground, outValue, true) &&
            outValue.type >= TypedValue.TYPE_FIRST_COLOR_INT &&
            outValue.type <= TypedValue.TYPE_LAST_COLOR_INT
        ) {
            return outValue.data
        }
        // windowBackground 非纯色时退回按亮暗取黑白
        return if (ThemeEngine.isNightMode(this)) Color.BLACK else Color.WHITE
    }

    /** IO 线程建立日志索引与诊断信息，UI 线程只挂按行虚拟化的 RecyclerView。 */
    private fun loadLog() {
        binding.logStatus.visibility = View.GONE
        binding.logLoading.visibility = View.GONE
        showLoadingIndicator()
        binding.upload.isEnabled = false
        lifecycleScope.launch {
            try {
                val source = withContext(Dispatchers.IO) {
                    val loaded = CrashLogSource.load(File(logPath))
                    // 页面已销毁时关闭句柄
                    if (!isActive) {
                        loaded.close()
                        throw CancellationException("Crash log loading cancelled")
                    }
                    loaded
                }
                logSource = source
                fatalErrorLogPath = source.fatalErrorLogPath
                binding.logList.adapter = CrashLogAdapter(source)
                hideLoadingIndicator()
                source.fabricError?.let {
                    showErrorDialog(this@JVMCrashActivity, it)
                }
            } catch (e: CancellationException) {
                hideLoadingIndicator()
                throw e
            } catch (e: Exception) {
                Logging.LOG.log(Level.WARNING, "Failed to read log file", e)
                hideLoadingIndicator()
                binding.logStatus.text = e.message ?: e.toString()
                binding.logStatus.visibility = View.VISIBLE
            } finally {
                binding.upload.isEnabled = true
            }
        }
    }

    override fun onClick(v: View?) {
        if (v === binding.restart) {
            val intent = Intent(this, SplashActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (intent.component != null) {
                intent.setAction(Intent.ACTION_MAIN)
                intent.addCategory(Intent.CATEGORY_LAUNCHER)
            }
            finish()
            startActivity(intent)
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
        if (v === binding.close) {
            finish()
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
        if (v === binding.upload) {
            try {
                var log = readLog()
                fatalErrorLogPath?.let {
                    log = "$log\n${readLog(it)}"
                }
                uploadLog(this, log)
            } catch (e: IOException) {
                showErrorDialog(this, R.string.upload_failed, e.message)
            }
        }
        if (v === binding.share) {
            shareLogFile(this, File(logPath))
        }
    }

    @Throws(IOException::class)
    private fun readLog(path: String = logPath): String {
        if (File(path).length() < 8 * 1024 * 1024) {
            return FileUtils.readText(File(path))
        }
        throw IOException("Log file is too large, please check the log file manually.")
    }

    companion object {
        private const val LOADING_INDICATOR_DELAY_MS = 150L

        @JvmStatic
        fun startCrashActivity(game: Boolean, context: Context, exitCode: Int, logPath: String?) {
            val intent = Intent(context, JVMCrashActivity::class.java)
            val bundle = Bundle()
            bundle.putBoolean("isGame", game)
            bundle.putInt("exitCode", exitCode)
            bundle.putString("logPath", logPath)
            intent.putExtras(bundle)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

private class CrashLogAdapter(private val source: CrashLogSource) :
    RecyclerView.Adapter<CrashLogAdapter.ViewHolder>() {

    class ViewHolder(val binding: ItemCrashLogLineBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ItemCrashLogLineBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.binding.logLine.text = source.lineAt(position)
    }

    override fun getItemCount(): Int = source.lineCount
}

package com.tungsten.fcl.activity

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.animation.BounceInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.postDelayed
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.mio.device.VulkanCapabilities
import com.mio.device.VulkanCheckManager
import com.mio.device.VulkanEnsureResult
import com.mio.device.normalizeMcVersion
import com.mio.device.supportFor
import com.mio.download.DownloadManager
import com.mio.manager.RendererManager
import com.mio.plugin.DriverPlugin
import com.mio.promo.QuarkPromo
import com.mio.ui.dialog.RendererSelectDialog
import com.mio.ui.dialog.VulkanCheckDialog
import com.mio.ui.popup.VersionSwitchPopup
import com.mio.util.AnimUtil
import com.mio.util.AnimUtil.Companion.interpolator
import com.mio.util.AnimUtil.Companion.startAfter
import com.mio.util.DisplayUtil
import com.mio.util.GuideStep
import com.mio.util.GuideTag
import com.mio.util.GuideUtil
import com.mio.util.ImageUtil
import com.mio.util.getLocalizedText
import com.mio.util.hasStringId
import com.mio.util.pixelAwareIcon
import com.tungsten.fcl.R
import com.tungsten.fcl.databinding.ActivityMainBinding
import com.tungsten.fcl.game.TexturesLoader
import com.tungsten.fcl.setting.Accounts
import com.tungsten.fcl.setting.ConfigHolder
import com.tungsten.fcl.setting.Controllers
import com.tungsten.fcl.setting.Profile
import com.tungsten.fcl.setting.Profiles
import com.tungsten.fcl.ui.UIManager
import com.tungsten.fcl.ui.download.common.DownloadSearchViewModel
import com.tungsten.fcl.ui.download.modpack.LocalModpackPage
import com.tungsten.fcl.ui.main.MainUI
import com.tungsten.fcl.ui.version.VersionListViewModel
import com.tungsten.fcl.ui.version.Versions
import com.tungsten.fcl.upgrade.UpdateChecker
import com.tungsten.fcl.util.LegalAgreement
import com.tungsten.fcl.util.StartupTimer
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.auth.Account
import com.tungsten.fclcore.auth.authlibinjector.AuthlibInjectorAccount
import com.tungsten.fclcore.auth.authlibinjector.AuthlibInjectorServer
import com.tungsten.fclcore.auth.yggdrasil.TextureModel
import com.tungsten.fclcore.download.LibraryAnalyzer
import com.tungsten.fclcore.download.LibraryAnalyzer.LibraryType
import com.tungsten.fclcore.fakefx.beans.binding.Bindings
import com.tungsten.fclcore.fakefx.beans.property.ObjectProperty
import com.tungsten.fclcore.fakefx.beans.property.SimpleObjectProperty
import com.tungsten.fclcore.fakefx.beans.value.ObservableValue
import com.tungsten.fclcore.mod.RemoteMod
import com.tungsten.fclcore.mod.RemoteMod.IMod
import com.tungsten.fclcore.mod.RemoteModRepository
import com.tungsten.fclcore.util.Logging.LOG
import com.tungsten.fclcore.util.fakefx.BindingMapping
import com.tungsten.fcllibrary.component.FCLActivity
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.component.theme.ThemeEngine
import com.tungsten.fcllibrary.component.ui.FCLPage
import com.tungsten.fcllibrary.component.view.FCLMenuView
import com.tungsten.fcllibrary.component.view.FCLMenuView.OnSelectListener
import com.tungsten.fcllibrary.util.ConvertUtils
import com.tungsten.fcllibrary.util.shareLogFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.function.Consumer
import java.util.logging.Level
import java.util.stream.Stream
import kotlin.math.abs
import kotlin.system.exitProcess

class MainActivity : FCLActivity(), OnSelectListener, View.OnClickListener {
    companion object {
        private lateinit var instance: WeakReference<MainActivity>

        @JvmStatic
        fun getInstance(): MainActivity {
            return instance.get()!!
        }
    }

    lateinit var binding: ActivityMainBinding
    private var _uiManager: UIManager? = null
    lateinit var uiManager: UIManager
    private lateinit var currentAccount: ObjectProperty<Account?>
    private lateinit var profile: Profile
    var isVersionLoading = false
    private var modpackHandled = false
    lateinit var permissionResultLauncher: ActivityResultLauncher<String>
    private lateinit var sharedPreferences: SharedPreferences
    private var rightMenuWidth = 0
    private var skinViewerWidth = 0

    /** 左右菜单是否互换位置（竖排菜单靠右、内容面板靠左，避免全屏时左侧菜单被摄像头遮挡） */
    private var swapMenus = false

    /** 右菜单显示/隐藏手势：双指在 right_menu 区域内水平滑动切换（左滑显示、右滑隐藏），不消费事件 */
    private var twoFingerStartX = 0f
    private var twoFingerStartY = 0f
    private var secondFingerStartX = 0f
    private var secondFingerStartY = 0f
    private var twoFingerTracking = false

    var mediaPlayer: MediaPlayer? = null
    private var videoPosition = 0

    /** 右列内容当前是否为下载面板（true 时波浪/账号等让位给任务列表） */
    private var downloadPanelOpen = false

    /** 是否有下载任务（收起面板时用于决定波浪指示器显隐） */
    private var hasTasks = false

    /** 通知点击进入后待执行的"定位到下载页"请求（uiManager 初始化前先排队） */
    private var pendingOpenDownload = false

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupTimer.mark("Main.onCreate.begin")
        super.onCreate(savedInstanceState)
        modpackHandled = savedInstanceState?.getBoolean("modpack_handled") ?: false
        instance = WeakReference(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        sharedPreferences = getSharedPreferences("launcher", MODE_PRIVATE)
        setContentView(binding.root)
        swapMenus = sharedPreferences.getBoolean("swapMenus", false)
        applyMenuPosition()
        StartupTimer.mark("Main.onCreate.content")
        // 协议版本更新后，进程被回收再由系统直接恢复主界面时不会经过启动页：回到启动页重新确认
        if (!LegalAgreement.isAccepted(this)) {
            startActivity(Intent(this, SplashActivity::class.java))
            finish()
            return
        }
        loadBackground()
        ThemeEngine.getInstance().addRefreshListener(themeRefreshListener)

        RemoteMod.registerEmptyRemoteMod(
            RemoteMod(
                "",
                "",
                getString(R.string.mods_broken_dependency_title),
                getString(R.string.mods_broken_dependency_desc),
                ArrayList(),
                "",
                "",
                object : IMod {
                    @Throws(IOException::class)
                    override fun loadDependencies(modRepository: RemoteModRepository): List<RemoteMod> {
                        throw IOException()
                    }

                    @Throws(IOException::class)
                    override fun loadVersions(modRepository: RemoteModRepository): Stream<RemoteMod.Version> {
                        throw IOException()
                    }

                    override fun loadScreenshots(modRepository: RemoteModRepository): MutableList<RemoteMod.Screenshot> {
                        throw IOException()
                    }
                },
                114514,
                ""
            )
        )

        if (!ConfigHolder.isInit()) {
            try {
                ConfigHolder.init()
                //当强制关闭进程时，不会经过SplashActivity，此时需要重新初始化
                RendererManager.init(this@MainActivity)
            } catch (e: IOException) {
                LOG.log(Level.WARNING, e.message)
            }
        }

        binding.apply {
            uiLayout.post {
                StartupTimer.mark("Main.post.begin")
                ThemeEngine.getInstance().registerEvent(leftMenu) {
                    updateLeftMenuBackground()
                }

                account.setOnClickListener(this@MainActivity)
                versionCard.setOnClickListener(this@MainActivity)
                // 长按版本卡片：就地弹出版本快速切换列表（点击条目切换版本，条目右侧按钮切换并启动）
                versionCard.setOnLongClickListener {
                    VersionSwitchPopup(this@MainActivity)
                        .show(binding.versionCard, binding.rightMenu) { id -> launchVersion(id) }
                    true
                }
                goSetting.setOnClickListener(this@MainActivity)
                start.setOnClickListener(this@MainActivity)
                start.setOnLongClickListener { view ->
                    // RendererSelectDialog 回调前已把选择写入版本设置（usesGlobal 时实为全局设置），
                    // 旧值须在对话框打开前捕获，取消时回滚才有效
                    val previousRenderer = Profiles.getSelectedProfile().versionSetting.renderer
                    RendererSelectDialog(this@MainActivity, false) { picked ->
                        val profile = Profiles.getSelectedProfile()
                        val versionId = profile.selectedVersion
                        val override = versionId?.let { profile.getEffectiveRendererOverride(it) }
                        if (versionId != null && override != null && override != picked.id) {
                            // 该版本有渲染器覆盖：此处修改会被遮蔽，提示后不直接启动，
                            // 只有更新/清除覆盖才沿用本次选择继续启动
                            val builder = FCLAlertDialog.Builder(this@MainActivity)
                            builder.setAlertLevel(FCLAlertDialog.AlertLevel.INFO)
                            builder.setMessage(
                                getString(
                                    R.string.message_warn_renderer_override_shadow,
                                    versionId,
                                    RendererManager.getRenderer(override).des
                                )
                            )
                            builder.setPositiveButton(getString(R.string.renderer_update_override)) {
                                profile.setRendererOverride(versionId, picked.id)
                                onClick(view)
                            }
                            builder.setNeutralButton(getString(R.string.renderer_clear_override)) {
                                profile.setRendererOverride(versionId, null)
                                onClick(view)
                            }
                            builder.setNegativeButton(getString(R.string.dialog_negative)) {
                                profile.versionSetting.renderer = previousRenderer
                            }
                            builder.create().show()
                        } else {
                            onClick(view)
                        }
                    }.show()
                    true
                }

                uiManager = UIManager(this@MainActivity, uiLayout)
                _uiManager = uiManager
                uiManager.registerDefaultBackEvent {
                    if (uiManager.currentUI === uiManager.mainUI) {
                        val i = Intent(Intent.ACTION_MAIN)
                        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        i.addCategory(Intent.CATEGORY_HOME)
                        startActivity(i)
                        exitProcess(0)
                    } else {
                        home.isSelected = true
                    }
                }
                uiManager.init()
                StartupTimer.mark("Main.post.uiManager")
                // 滑动切换页面时同步左侧菜单高亮与标题（复用 setSelected 触发 onSelect 的机制）
                uiManager.pageSelectedListener = { position ->
                    when (position) {
                        0 -> {
                            refreshMenuView(home)
                            home.setSelected(true)
                            // 主页重建/重新进入时应用皮肤位置状态（right_menu 隐藏则固定；
                            // skinViewerWidth 仅在隐藏右菜单时捕获，未捕获过（为 0）时保持默认百分比布局，
                            // 否则会把皮肤宽度设为 0 导致模型消失
                            fixSkinViewerPosition(binding.rightMenu.visibility != View.VISIBLE && skinViewerWidth > 0)
                        }

                        1 -> {
                            refreshMenuView(manage)
                            manage.setSelected(true)
                        }

                        2 -> {
                            refreshMenuView(download)
                            download.setSelected(true)
                        }

                        3 -> {
                            refreshMenuView(controller)
                            controller.setSelected(true)
                        }

                        4 -> {
                            refreshMenuView(multiplayer)
                            multiplayer.setSelected(true)
                        }

                        5 -> {
                            refreshMenuView(setting)
                            setting.setSelected(true)
                        }

                        6 -> {
                            refreshMenuView(null)
                            title.setTextWithAnim(getString(R.string.account))
                        }

                        7 -> {
                            refreshMenuView(null)
                            title.setTextWithAnim(getString(R.string.version))
                        }
                    }
                }
                // 点击左侧菜单项：始终播放选中动画（已选中时重复点击也能触发），选中与切换逻辑沿用 setSelected
                listOf(home, manage, download, controller, multiplayer, setting).forEach { menu ->
                    menu.setOnClickListener {
                        playMenuAnim(menu)
                        menu.setSelected(true)
                    }
                }
                home.setOnSelectListener(this@MainActivity)
                manage.setOnSelectListener(this@MainActivity)
                download.setOnSelectListener(this@MainActivity)
                controller.setOnSelectListener(this@MainActivity)
                multiplayer.setOnSelectListener(this@MainActivity)
                setting.setOnSelectListener(this@MainActivity)
                home.setSelected(true)
                home.setOnLongClickListener {
                    shareLogFile(this@MainActivity, FCLPath.getLatestGameLog())
                    true
                }
                back.setOnClickListener(this@MainActivity)
                back.setOnLongClickListener {
                    startActivity(Intent(this@MainActivity, ShellActivity::class.java))
                    true
                }
                UpdateChecker.getInstance().checkAuto(this@MainActivity).start()
                if (!checkNotificationPermission() && getSharedPreferences(
                        "launcher",
                        MODE_PRIVATE
                    ).getBoolean("check_notification_permission", true)
                ) {
                    getSharedPreferences("launcher", MODE_PRIVATE).edit {
                        putBoolean("check_notification_permission", false)
                    }
                    FCLAlertDialog.Builder(this@MainActivity)
                        .setMessage(getString(R.string.notification_permission))
                        .setPositiveButton {
                            requestNotificationPermission()
                        }
                        .setNegativeButton {}
                        .create()
                        .show()
                }
                if (!modpackHandled) {
                    handleModpack(intent)
                }
                setupAccountDisplay()
                setupVersionDisplay()
                StartupTimer.mark("Main.post.version")
                playAnim()
                StartupTimer.mark("Main.post.end")
                // 引导在入场动画播完后弹出；动画时长随 animationSpeed 缩放，最末组延迟 700ms。
                // 顺序按视觉动线：右侧（账户/版本卡片/启动）→ 左侧菜单自上而下；
                // account 步骤仅在没有账户时展示（添加过账户的用户无需引导）
                val animationSpeed = ThemeEngine.getInstance().getTheme().animationSpeed
                uiLayout.postDelayed((animationSpeed + 7) * 100L) {
                    GuideUtil.show(
                        activity = this@MainActivity,
                        *buildList {
                            if (Accounts.getAccounts().isEmpty()) {
                                add(
                                    GuideStep(
                                        GuideTag.Account,
                                        account,
                                        getString(R.string.guide_account)
                                    )
                                )
                            }
                            add(
                                GuideStep(
                                    GuideTag.VersionCard,
                                    versionCard,
                                    getString(R.string.guide_version_card)
                                )
                            )
                            add(GuideStep(GuideTag.Start, start, getString(R.string.guide_start)))
                            add(
                                GuideStep(
                                    GuideTag.Manage,
                                    manage,
                                    getString(R.string.guide_manage)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Download,
                                    download,
                                    getString(R.string.guide_download)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Controller,
                                    controller,
                                    getString(R.string.guide_controller)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Multiplayer,
                                    multiplayer,
                                    getString(R.string.guide_multiplayer)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Theme2,
                                    setting,
                                    getString(R.string.guide_theme2)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.ShareLog,
                                    home,
                                    getString(R.string.guide_share_log)
                                )
                            )
                            // 皮肤模型引导：关闭皮肤模型显示时视图不可见，GuideUtil 自动跳过
                            add(
                                GuideStep(
                                    GuideTag.SkinModel,
                                    UIManager.instance.mainUI.skinViewer,
                                    getString(R.string.guide_skin_model)
                                )
                            )
                        }.toTypedArray()
                    )
                }
            }
        }
        permissionResultLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            }
        // 下载管理：有任务时右侧菜单顶部显示波浪进度，点击切换为下载面板内容
        binding.downloadPanel.onCloseRequest = { closeDownloadPanel() }
        binding.downloadWaveProgress.setOnClickListener {
            if (downloadPanelOpen) closeDownloadPanel() else openDownloadPanel()
        }
        lifecycleScope.launch {
            var tasksEmpty = true
            DownloadManager.tasks.collect { tasks ->
                binding.downloadPanel.updateTasks(tasks)
                hasTasks = tasks.isNotEmpty()
                if (tasks.isEmpty()) {
                    if (downloadPanelOpen) closeDownloadPanel()
                    else binding.downloadWaveProgress.visibility = View.GONE
                } else if (tasksEmpty) {
                    // 从无任务变为有任务：自动展开面板
                    openDownloadPanel()
                }
                tasksEmpty = tasks.isEmpty()
            }
        }
        // 聚合进度随任务进度变化实时推送，驱动波浪指示器
        lifecycleScope.launch {
            DownloadManager.progress.collect { progress ->
                binding.downloadWaveProgress.setProgress(progress)
            }
        }
        // 通知点击进入：定位到下载页并展开面板（此时 uiManager 可能尚未初始化，先排队）
        handleNotificationIntent(intent)
        applyPendingOpenDownload()
        setupLiveBackground()
        // 首帧打点：区分首次布局与首次绘制完成的时刻
        binding.root.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                binding.root.viewTreeObserver.removeOnGlobalLayoutListener(this)
                StartupTimer.mark("Main.layoutDone")
            }
        })
        binding.root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                binding.root.viewTreeObserver.removeOnPreDrawListener(this)
                StartupTimer.mark("Main.firstDraw")
                return true
            }
        })
        StartupTimer.mark("Main.onCreate.end")
    }

    /** 通知点击进入启动器时，切换到下载页并展开面板 */
    private fun handleNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(DownloadManager.EXTRA_OPEN_PANEL, false) == true) {
            pendingOpenDownload = true
            applyPendingOpenDownload()
        }
    }

    private fun applyPendingOpenDownload() {
        if (!pendingOpenDownload) return
        if (_uiManager == null) return
        uiManager.switchUI(uiManager.downloadUI)
        openDownloadPanel()
        pendingOpenDownload = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            _uiManager?.onBackPressed()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 仅分析手势（不消费事件），用于右菜单显示/隐藏
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 恰好两根手指按下时记录两指起始位置
                if (ev.pointerCount == 2) {
                    twoFingerStartX = ev.getX(0)
                    twoFingerStartY = ev.getY(0)
                    secondFingerStartX = ev.getX(1)
                    secondFingerStartY = ev.getY(1)
                    twoFingerTracking = true
                } else {
                    twoFingerTracking = false
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (twoFingerTracking && ev.pointerCount >= 2) {
                    val centerX = (ev.getX(0) + ev.getX(1)) / 2
                    val centerY = (ev.getY(0) + ev.getY(1)) / 2
                    val startCenterX = (twoFingerStartX + secondFingerStartX) / 2
                    val startCenterY = (twoFingerStartY + secondFingerStartY) / 2
                    val dx = centerX - startCenterX
                    val dy = centerY - startCenterY
                    // 水平位移超过阈值且为主导方向时触发，一次手势只触发一次
                    if (abs(dx) > ViewConfiguration.get(this).scaledTouchSlop * 3f && abs(dx) > abs(
                            dy
                        )
                    ) {
                        twoFingerTracking = false
                        // 仅当两指起始位置都在 right_menu 区域内才触发
                        // （菜单隐藏时无布局尺寸，按隐藏前记录的宽度推算菜单侧区域）
                        val menu = binding.rightMenu
                        val menuWidth = if (menu.width > 0) menu.width else rightMenuWidth
                        val screenWidth = binding.root.width
                        val inRightMenu = { x: Float ->
                            if (swapMenus) x <= menuWidth
                            else x >= screenWidth - menuWidth && x <= screenWidth
                        }
                        if (inRightMenu(twoFingerStartX) && inRightMenu(secondFingerStartX)) {
                            // 交换后菜单在左侧，右滑显示、左滑隐藏
                            val show = if (swapMenus) dx > 0 else dx < 0
                            if (show) {
                                if (binding.rightMenu.visibility != View.VISIBLE) showRightMenu()
                            } else {
                                if (binding.rightMenu.isVisible) hideRightMenu()
                            }
                        }
                    }
                }
            }

            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> twoFingerTracking = false
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        StartupTimer.mark("Main.attached")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("modpack_handled", modpackHandled)
    }

    override fun onPause() {
        super.onPause()
        _uiManager?.onPause()
        if (shouldPlayVideo() && binding.videoView.isPlaying) {
            videoPosition = binding.videoView.currentPosition
            binding.videoView.pause()
        }
    }

    override fun onResume() {
        super.onResume()
        StartupTimer.mark("Main.onResume")
        _uiManager?.onResume()
        if (shouldPlayVideo() && !binding.videoView.isPlaying) {
            binding.videoView.seekTo(videoPosition)
            binding.videoView.start()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 亮暗切换时 FCLActivity.onConfigurationChanged 会调 refreshTheme，
        // 背景由 themeRefreshListener 统一刷新；强制亮/暗模式（AppCompat 不触发
        // onConfigurationChanged）由 LauncherSettingPage 切换时显式 refreshTheme
    }

    /** 按当前亮暗模式加载主界面背景（Theme.getBackground 按亮暗动态返回）。
     *  ThemeEngine 的刷新回调是全局 Handler 异步排队，Activity 销毁后仍未执行的
     *  回调会持有已销毁实例，这里需跳过 */
    private fun loadBackground() {
        if (isDestroyed || isFinishing) return
        ImageUtil.loadInto(
            binding.background,
            ThemeEngine.getInstance().getTheme().getBackground(this)
        )
    }

    /** 主题刷新时重新加载背景与按钮配色（onDestroy 注销，防止持有已销毁实例） */
    private val themeRefreshListener = Runnable {
        loadBackground()
        updateColor()
    }

    override fun onDestroy() {
        super.onDestroy()
        ThemeEngine.getInstance().removeRefreshListener(themeRefreshListener)
        // 配置变化重建后 ViewModel 保留：下载页缓存在其中的列表 adapter 仍引用本实例及其页面视图，及时释放
        if (isChangingConfigurations) {
            ViewModelProvider(this).get(DownloadSearchViewModel::class.java).releaseAdapters()
        }
        if (shouldPlayVideo()) {
            mediaPlayer = null
            binding.videoView.stopPlayback()
        }
    }

    override fun onSelect(view: FCLMenuView) {
        refreshMenuView(view)
        binding.apply {
            when (view) {
                home -> {
                    title.setTextWithAnim(getString(R.string.app_name) + " " + getString(R.string.app_version))
                    uiManager.switchUI(uiManager.mainUI)
                }

                manage -> {
                    val version = Profiles.getSelectedProfile().selectedVersion
                    if (version == null) {
                        refreshMenuView(null)
                        // 标题动画由 pageSelectedListener 的版本页分支统一触发，此处不再重复调用
                        uiManager.switchUI(uiManager.versionUI)
                    } else {
                        title.setTextWithAnim(getString(R.string.manage))
                        uiManager.manageUI.setVersion(version, Profiles.getSelectedProfile())
                        uiManager.switchUI(uiManager.manageUI)
                    }
                }

                download -> {
                    title.setTextWithAnim(getString(R.string.download))
                    uiManager.switchUI(uiManager.downloadUI)
                }

                controller -> {
                    title.setTextWithAnim(getString(R.string.controller))
                    uiManager.switchUI(uiManager.controllerUI)
                }

                multiplayer -> {
                    title.setTextWithAnim(getString(R.string.terracotta))
                    uiManager.switchUI(uiManager.multiplayerUI)
                }

                setting -> {
                    title.setTextWithAnim(getString(R.string.setting))
                    uiManager.switchUI(uiManager.settingUI)
                }
            }
        }
    }

    /**
     * 点击左侧菜单项时播放的选中动画（旋转 + 缩放），重复点击可无限触发
     */
    private fun playMenuAnim(view: FCLMenuView) {
        val speed = ThemeEngine.getInstance().getTheme().animationSpeed
        AnimUtil.playRotation(view, speed * 100L, 0f, 360f)
            .interpolator(OvershootInterpolator()).start()
        AnimUtil.playScaleX(view, speed * 100L, 1f, 2f, 1f).start()
        AnimUtil.playScaleY(view, speed * 100L, 1f, 2f, 1f).start()
    }

    private fun showRightMenu() {
        val menu = binding.rightMenu
        menu.visibility = View.VISIBLE
        menu.translationX = menuHiddenOffset()
        menu.animate().translationX(0f).setDuration(200).start()
        fixSkinViewerPosition(false)
    }

    private fun hideRightMenu() {
        val menu = binding.rightMenu
        rightMenuWidth = menu.width
        // 记录皮肤当前宽度（隐藏后内容区扩展，用于固定皮肤位置）
        val ui = UIManager.instance.currentUI
        if (ui is MainUI) {
            skinViewerWidth = ui.contentView.findViewById<View>(R.id.skin_viewer).width
        }
        menu.animate().translationX(menuHiddenOffset()).setDuration(200).withEndAction {
            menu.visibility = View.GONE
            menu.translationX = 0f
            fixSkinViewerPosition(true)
        }.start()
    }

    /** 右菜单收起时的平移量：向所在屏幕边缘外侧滑出（交换后菜单在左侧，向左滑出） */
    private fun menuHiddenOffset(): Float =
        if (swapMenus) -rightMenuWidth.toFloat() else rightMenuWidth.toFloat()

    /**
     * right_menu 隐藏时内容区扩展为全宽，但皮肤预览固定在原位置：
     * 宽度保持原值，end 侧留出菜单宽度。
     * 交换后右菜单在左侧，隐藏时内容区向左扩展，靠右约束的皮肤预览位置不变，无需修正。
     */
    private fun fixSkinViewerPosition(fix: Boolean) {
        if (swapMenus) return
        val ui = UIManager.instance.currentUI
        if (ui !is MainUI) return
        val skin = ui.contentView.findViewById<View>(R.id.skin_viewer)
        val params = skin.layoutParams as ConstraintLayout.LayoutParams
        if (fix) {
            params.width = skinViewerWidth
            params.matchConstraintPercentWidth = -1f
            params.marginEnd = rightMenuWidth
        } else {
            params.width = 0
            params.matchConstraintPercentWidth = 0.5f
            params.marginEnd = 0
        }
        skin.layoutParams = params
    }

    /**
     * 按 [swapMenus] 应用左右菜单位置：竖排菜单与内容面板交换屏幕两侧，
     * 内容区始终夹在两者之间，菜单项靠向菜单所在的屏幕边缘。
     */
    private fun applyMenuPosition() {
        binding.apply {
            val set = ConstraintSet()
            set.clone(root)
            // 内容面板宽度始终为屏幕宽的 25%，交换后保持
            set.constrainPercentWidth(rightMenu.id, 0.25f)
            if (swapMenus) {
                set.clear(leftMenu.id, ConstraintSet.START)
                set.connect(leftMenu.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
                set.clear(rightMenu.id, ConstraintSet.END)
                set.connect(rightMenu.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.clear(uiLayout.id, ConstraintSet.START)
                set.clear(uiLayout.id, ConstraintSet.END)
                set.connect(uiLayout.id, ConstraintSet.START, rightMenu.id, ConstraintSet.END)
                set.connect(uiLayout.id, ConstraintSet.END, leftMenu.id, ConstraintSet.START)
            } else {
                set.clear(leftMenu.id, ConstraintSet.END)
                set.connect(leftMenu.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.clear(rightMenu.id, ConstraintSet.START)
                set.connect(rightMenu.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
                set.clear(uiLayout.id, ConstraintSet.START)
                set.clear(uiLayout.id, ConstraintSet.END)
                set.connect(uiLayout.id, ConstraintSet.START, leftMenu.id, ConstraintSet.END)
                set.connect(uiLayout.id, ConstraintSet.END, rightMenu.id, ConstraintSet.START)
            }
            set.applyTo(root)

            // 竖排菜单项贴向菜单所在的屏幕边缘
            val itemSet = ConstraintSet()
            itemSet.clone(leftMenu)
            for (i in 0 until leftMenu.childCount) {
                val childId = leftMenu.getChildAt(i).id
                if (childId == View.NO_ID) continue
                if (swapMenus) {
                    itemSet.clear(childId, ConstraintSet.START)
                    itemSet.connect(childId, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
                } else {
                    itemSet.clear(childId, ConstraintSet.END)
                    itemSet.connect(childId, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                }
            }
            itemSet.applyTo(leftMenu)
        }
        updateLeftMenuBackground()
        binding.rightMenu.setBackgroundResource(
            if (swapMenus) R.drawable.bg_right_menu_swapped else R.drawable.bg_right_menu
        )
    }

    /** 切换左右菜单位置并立即生效（设置页开关调用） */
    fun setSwapMenus(swap: Boolean) {
        if (swapMenus == swap) return
        swapMenus = swap
        applyMenuPosition()
        binding.rightMenu.translationX = 0f
        fixSkinViewerPosition(false)
    }

    /** 竖排菜单背景：贴屏幕边缘的一侧为直角，另一侧为圆角，交换后方向镜像 */
    private fun updateLeftMenuBackground() {
        val radius = ConvertUtils.dip2px(this, 8f).toFloat()
        binding.leftMenu.background = GradientDrawable().apply {
            setColor(ThemeEngine.getInstance().getTheme().getColor())
            shape = GradientDrawable.RECTANGLE
            cornerRadii = if (swapMenus) {
                floatArrayOf(radius, radius, 0f, 0f, 0f, 0f, radius, radius)
            } else {
                floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
            }
        }
    }

    /** 展开下载面板：常规内容向下滑出、面板自上方滑入；右菜单隐藏或尚未布局时静态切换 */
    private fun openDownloadPanel() {
        if (downloadPanelOpen) return
        binding.apply {
            val menuReady = rightMenu.isVisible &&
                    rightMenuContent.height > 0 && downloadPanel.height > 0
            if (!menuReady) {
                // 菜单隐藏或首帧未布局（如通知冷启动）：面板直接作为列内容（随菜单）出现
                rightMenuContent.visibility = View.INVISIBLE
                downloadPanel.apply { visibility = View.VISIBLE; translationY = 0f }
                if (rightMenu.visibility != View.VISIBLE) showRightMenu()
            } else {
                // 常规内容向下滑出
                rightMenuContent.animate().translationY(rightMenuContent.height.toFloat())
                    .setDuration(200)
                    .withEndAction {
                        // 期间可能已被收起，仅在仍处于展开态时收尾
                        if (downloadPanelOpen) {
                            rightMenuContent.visibility = View.INVISIBLE
                            rightMenuContent.translationY = 0f
                        }
                    }
                    .start()
                // 面板自上方滑入
                downloadPanel.visibility = View.VISIBLE
                downloadPanel.translationY = -downloadPanel.height.toFloat()
                downloadPanel.animate().translationY(0f).setDuration(200).start()
            }
            downloadPanelOpen = true
        }
    }

    /** 收起下载面板：面板向上滑出、常规内容自下方滑入；波浪指示器按任务状态恢复 */
    private fun closeDownloadPanel() {
        if (!downloadPanelOpen) return
        binding.apply {
            val menuReady = rightMenu.isVisible &&
                    rightMenuContent.height > 0 && downloadPanel.height > 0
            if (!menuReady) {
                // 菜单隐藏或尚未布局：直接静态恢复内容
                downloadPanel.apply { visibility = View.INVISIBLE; translationY = 0f }
                rightMenuContent.visibility = View.VISIBLE
                downloadWaveProgress.visibility = if (hasTasks) View.VISIBLE else View.GONE
            } else {
                // 面板自上方滑出
                downloadPanel.animate().translationY(-downloadPanel.height.toFloat())
                    .setDuration(200)
                    .withEndAction {
                        // 期间可能已被重新展开，仅在仍处于收起态时收尾
                        if (!downloadPanelOpen) {
                            downloadPanel.visibility = View.INVISIBLE
                            downloadPanel.translationY = 0f
                        }
                    }
                    .start()
                // 常规内容自下方滑入（波浪显隐按当前任务状态决定）
                downloadWaveProgress.visibility = if (hasTasks) View.VISIBLE else View.GONE
                rightMenuContent.visibility = View.VISIBLE
                rightMenuContent.translationY = rightMenuContent.height.toFloat()
                rightMenuContent.animate().translationY(0f).setDuration(200).start()
            }
            downloadPanelOpen = false
        }
    }

    fun refreshMenuView(view: FCLMenuView?) {
        binding.leftMenu.forEach {
            if (it is FCLMenuView && it != view) {
                it.isSelected = false
            }
        }
    }

    override fun onClick(view: View) {
        binding.apply {
            if (view === account && uiManager.currentUI !== uiManager.accountUI) {
                refreshMenuView(null)
                // 标题动画由 pageSelectedListener 的账户页分支统一触发，此处不再重复调用
                uiManager.switchUI(uiManager.accountUI)
            }
            if (view === versionCard && uiManager.currentUI !== uiManager.versionUI) {
                refreshMenuView(null)
                // 标题动画由 pageSelectedListener 的版本页分支统一触发，此处不再重复调用
                uiManager.switchUI(uiManager.versionUI)
            }
            if (view === back) {
                uiManager.onBackPressed()
            }
            if (view === start) {
                launchVersion(Profiles.getSelectedVersion())
            }
            if (view === goSetting) {
                val profile = Profiles.getSelectedProfile()
                // 菜单项已处于选中态时 setSelected(true) 不再触发 onSelect，需兜底完成切页
                if (profile.versionSetting.isUsesGlobal) {
                    setting.isSelected = true
                    if (uiManager.currentUI !== uiManager.settingUI) {
                        title.setTextWithAnim(getString(R.string.setting))
                        uiManager.switchUI(uiManager.settingUI)
                    }
                    val tab = uiManager.settingUI.tabLayout.getTabAt(0)
                    uiManager.settingUI.tabLayout.selectTab(tab)
                } else {
                    manage.isSelected = true
                    if (uiManager.currentUI !== uiManager.manageUI) {
                        title.setTextWithAnim(getString(R.string.manage))
                        // 走到该分支说明选中版本存在独立设置，selectedVersion 必不为 null
                        uiManager.manageUI.setVersion(profile.selectedVersion!!, profile)
                        uiManager.switchUI(uiManager.manageUI)
                    }
                    val tab = uiManager.manageUI.tabLayout.getTabAt(0)
                    uiManager.manageUI.tabLayout.selectTab(tab)
                }
            }
        }
    }

    /**
     * 启动指定版本（null 表示当前选中版本，与启动按钮一致）；
     * 控制器未初始化时提示并晃动启动按钮
     */
    private fun launchVersion(versionId: String?) {
        val selectedProfile = Profiles.getSelectedProfile()
        // 版本仓库仍在后台加载：此时无法校验版本，提示后中止
        if (!selectedProfile.repository.isLoaded) {
            binding.title.setTextWithAnim(getString(R.string.version_loading))
            return
        }
        if (!Controllers.isInitialized()) {
            binding.title.setTextWithAnim(getString(R.string.message_loading_controllers))
            AnimUtil.playTranslationX(binding.start, 700, 0f, 50f, -50f, 50f, -50f, 0f)
                .interpolator(OvershootInterpolator()).start()
            return
        }
        QuarkPromo.interceptLaunch(this) {
            DriverPlugin.selected = runCatching {
                DriverPlugin.driverList.find {
                    it.driver == selectedProfile.getVersionSetting(versionId).driver
                }
            }.getOrNull() ?: DriverPlugin.driverList[0]
            refreshScreenSize()
            DisplayUtil.refreshDisplayMetrics(this)
            checkVulkanThenLaunch(selectedProfile, versionId)
        }
    }

    /**
     * 启动前校验 26.2+（带 Vulkan 渲染后端）版本的设备支持情况：
     * OpenGL 后端不经过 Vulkan，直接启动；缓存判定支持则直接启动，
     * 无缓存时询问是否检测，不支持时按已缓存结论警告并提示可改用 OpenGL 后端
     */
    private fun checkVulkanThenLaunch(profile: Profile, versionId: String?) {
        lifecycleScope.launch {
            val launchId = versionId ?: Profiles.getSelectedVersion()
            val gameVersion = withContext(Dispatchers.IO) {
                launchId?.let {
                    runCatching { profile.repository.getGameVersion(it).orElse(null) }.getOrNull()
                }
            }
            if (gameVersion == null || !VulkanCheckManager.hasVulkanBackend(gameVersion)) {
                doLaunchVersion(profile, versionId)
                return@launch
            }
            val versionSetting = profile.getVersionSetting(launchId)
            if (versionSetting.isNotCheckVulkan) {
                doLaunchVersion(profile, versionId)
                return@launch
            }
            //显式选择 OpenGL 后端时不经过 Vulkan，无需检测
            if (versionSetting.graphicsBackend == "opengl") {
                doLaunchVersion(profile, versionId)
                return@launch
            }
            val useCustomDriver = !versionSetting.isVKDriverSystem
            val driver = if (useCustomDriver) {
                DriverPlugin.driverList.find { it.driver == versionSetting.driver }
                    ?: DriverPlugin.driverList[0]
            } else null
            when (VulkanCheckManager.ensureSupported(gameVersion, useCustomDriver, driver)) {
                VulkanEnsureResult.SUPPORTED -> doLaunchVersion(profile, versionId)
                VulkanEnsureResult.NEED_CHECK ->
                    promptVulkanCheck(gameVersion, useCustomDriver, driver, profile, versionId)

                VulkanEnsureResult.UNSUPPORTED ->
                    warnVulkanUnsupported(profile, versionId)
            }
        }
    }

    /** 缓存判定不支持时沿用已缓存结论警告，不再重复检测；可改用 OpenGL 后端启动 */
    private fun warnVulkanUnsupported(profile: Profile, versionId: String?) {
        val builder = FCLAlertDialog.Builder(this)
        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
        builder.setMessage(getString(R.string.vulkan_check_launch_warning_cached))
        builder.setPositiveButton(getString(R.string.vulkan_check_launch_continue)) {
            doLaunchVersion(profile, versionId)
        }
        builder.setNegativeButton { }
        builder.create().show()
    }

    /** 无有效检测结果时询问用户是否立即检测；取消则不检测直接启动 */
    private fun promptVulkanCheck(
        gameVersion: String,
        useCustomDriver: Boolean,
        driver: DriverPlugin.Driver?,
        profile: Profile,
        versionId: String?
    ) {
        val builder = FCLAlertDialog.Builder(this)
        builder.setAlertLevel(FCLAlertDialog.AlertLevel.INFO)
        builder.setMessage(getString(R.string.vulkan_check_launch_tip))
        builder.setPositiveButton(getString(R.string.dialog_positive)) {
            lifecycleScope.launch {
                runVulkanCheckAndDecide(gameVersion, useCustomDriver, driver, profile, versionId)
            }
        }
        builder.setNegativeButton { doLaunchVersion(profile, versionId) }
        builder.create().show()
    }

    /** 执行检测并弹出结果对话框，用户确认后按支持情况继续启动 */
    private suspend fun runVulkanCheckAndDecide(
        gameVersion: String,
        useCustomDriver: Boolean,
        driver: DriverPlugin.Driver?,
        profile: Profile,
        versionId: String?
    ) {
        val capabilities = withContext(Dispatchers.IO) {
            VulkanCheckManager.check(useCustomDriver, driver)
        }
        // 对话框展示实际生效的驱动：请求自定义驱动但加载失败回落系统加载器时显示系统驱动
        val usedCustomDriver = capabilities?.usedCustomDriver == true
        val driverName = if (usedCustomDriver) driver?.driver else null
        VulkanCheckDialog(this, capabilities, usedCustomDriver, driverName) {
            decideVulkanLaunch(gameVersion, capabilities, profile, versionId)
        }.show()
    }

    /** 检测后不满足依赖时警告缺失项，仍允许用户继续启动 */
    private fun decideVulkanLaunch(
        gameVersion: String,
        capabilities: VulkanCapabilities?,
        profile: Profile,
        versionId: String?
    ) {
        val support = capabilities?.supportFor(normalizeMcVersion(gameVersion))
        if (support?.isSupported == true) {
            doLaunchVersion(profile, versionId)
            return
        }
        val message = if (support == null) {
            //检测失败没有缺失项可展示，使用不含明细的说明
            getString(R.string.vulkan_check_launch_warning_cached)
        } else {
            getString(
                R.string.vulkan_check_launch_warning,
                support.missingRequired.joinToString("\n") { "· ${it.dependency.name}" }
            )
        }
        val builder = FCLAlertDialog.Builder(this)
        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
        builder.setMessage(message)
        builder.setPositiveButton(getString(R.string.vulkan_check_launch_continue)) {
            doLaunchVersion(profile, versionId)
        }
        builder.setNegativeButton { }
        builder.create().show()
    }

    private fun doLaunchVersion(profile: Profile, versionId: String?) {
        Versions.launch(this, profile, versionId)
    }

    private fun setupAccountDisplay() {
        binding.apply {
            currentAccount = object : SimpleObjectProperty<Account?>() {
                override fun invalidated() {
                    val account = get()
                    if (account == null) {
                        accountName.stringProperty().unbind()
                        accountHint.stringProperty().unbind()
                        avatar.imageProperty().unbind()
                        accountName.text = getString(R.string.account_state_no_account)
                        accountHint.text = getString(R.string.account_state_add)
                        avatar.setBackgroundDrawable(
                            TexturesLoader.toAvatar(
                                TexturesLoader.getDefaultSkin(TextureModel.ALEX).image(),
                                ConvertUtils.dip2px(
                                    this@MainActivity, 52f
                                )
                            ).toDrawable(resources)
                        )
                    } else {
                        accountName.stringProperty()
                            .bind(BindingMapping.of(account) { obj: Account -> obj.character })
                        accountHint.stringProperty()
                            .bind(accountSubtitle(this@MainActivity, account))
                        avatar.imageProperty().unbind()
                        avatar.imageProperty().bind(
                            TexturesLoader.avatarBinding(
                                account, ConvertUtils.dip2px(
                                    this@MainActivity, 52f
                                )
                            )
                        )
                    }
                }
            }
            (currentAccount as SimpleObjectProperty<Account?>).bind(Accounts.selectedAccountProperty())
        }
    }

    fun refreshAvatar(account: Account) {
        lifecycleScope.launch {
            if (currentAccount.get() === account) {
                binding.avatar.imageProperty().unbind()
                binding.avatar.imageProperty().bind(
                    TexturesLoader.avatarBinding(
                        currentAccount.get(), ConvertUtils.dip2px(
                            this@MainActivity, 52f
                        )
                    )
                )
            }
        }
    }

    private fun loadVersion(version: String?) {
        profile = Profiles.getSelectedProfile()
        StartupTimer.mark("Main.loadVersion.begin ${version ?: "null"}")
        isVersionLoading = true
        binding.versionProgress.visibility = View.VISIBLE
        // 版本仓库尚未加载完成（启动后后台加载中）：保持进度态，加载完成由 versionsRefreshed 重入
        if (!profile.repository.isLoaded) return
        if (version != null && profile.repository.hasVersion(version)) {
            lifecycleScope.launch(Dispatchers.IO) {
                var game: String? = null
                runCatching {
                    game = profile.repository.getGameVersion(version)
                        .orElse(getString(R.string.message_unknown))
                }
                if (game == null) return@launch
                val libraries = StringBuilder(game)
                val analyzer = LibraryAnalyzer.analyze(
                    profile.repository.getResolvedPreservingPatchesVersion(
                        version
                    ),
                    profile.repository.getGameVersion(version).orElse(null)
                )
                for (mark in analyzer) {
                    val libraryId = mark.libraryId
                    val libraryVersion = mark.libraryVersion
                    if (libraryId == LibraryType.MINECRAFT.patchId) continue
                    if (hasStringId(
                            this@MainActivity,
                            "install_installer_" + libraryId.replace("-", "_")
                        )
                    ) {
                        libraries.append(", ").append(
                            getLocalizedText(
                                this@MainActivity,
                                "install_installer_" + libraryId.replace("-", "_")
                            )
                        )
                        if (libraryVersion != null) libraries.append(": ").append(
                            libraryVersion.replace(
                                "(?i)$libraryId".toRegex(), ""
                            )
                        )
                    }
                }
                val drawable = profile.repository.getVersionIconImage(version)
                withContext(Dispatchers.Main) {
                    isVersionLoading = false
                    binding.versionProgress.visibility = View.GONE
                    binding.versionName.text = version
                    binding.versionName.isSelected = true
                    binding.versionHint.text = libraries
                    binding.versionHint.isVisible = true
                    binding.icon.setImageDrawable(drawable)
                    StartupTimer.mark("Main.loadVersion.end $version")
                }
            }
        } else {
            isVersionLoading = false
            binding.versionProgress.visibility = View.GONE
            binding.versionName.text = getString(R.string.version_no_version)
            binding.versionHint.isVisible = false
            binding.icon.setImageDrawable(pixelAwareIcon(this, R.drawable.img_grass))
        }
    }

    private fun setupVersionDisplay() {
        // 选中版本变化或版本仓库刷新完成时刷新主界面版本显示（Repository 单例 StateFlow，随 Activity 生命周期取消）：
        // 启动阶段版本在后台加载，加载完成前保持进度态，完成后由 versionsRefreshed tick 重载
        lifecycleScope.launch {
            combine(Profiles.selectedVersion, Profiles.versionsRefreshed) { version, _ -> version }
                .collect { loadVersion(it) }
        }
        // 预创建版本列表 VM（selectedProfile/tick 驱动，自动加载并随版本刷新重算），
        // 主界面快速切换弹窗与版本列表页共享同一份状态
        ViewModelProvider(this).get(VersionListViewModel::class.java)
    }

    private fun accountSubtitle(context: Context, account: Account): ObservableValue<String> {
        return if (account is AuthlibInjectorAccount) {
            BindingMapping.of(account.server) { obj: AuthlibInjectorServer -> obj.name }
        } else {
            Bindings.createStringBinding({
                Accounts.getLocalizedLoginTypeName(
                    context,
                    Accounts.getAccountFactory(account)
                )
            })
        }
    }

    private fun updateColor() {
        if (isDestroyed || isFinishing) return
        binding.apply {
            start.background = createBackground()
        }
    }

    private fun createBackground(): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ConvertUtils.dip2px(this@MainActivity, 8f).toFloat()
            setStroke(
                ConvertUtils.dip2px(this@MainActivity, 1f),
                ThemeEngine.getInstance().getTheme().getColor2()
            )
        }
    }

    private fun playAnim() {
        binding.apply {
            val speed = ThemeEngine.getInstance().getTheme().animationSpeed
            // 入场方向随菜单位置镜像：菜单从所在屏幕边缘滑入
            val menuOffset = if (swapMenus) 100f else -100f
            AnimUtil.playTranslationX(
                listOf(leftMenu),
                speed * 100L,
                menuOffset,
                0f
            ).forEach {
                it.interpolator(BounceInterpolator()).start()
            }
            AnimUtil.playTranslationX(
                listOf(rightMenu),
                speed * 100L,
                -menuOffset,
                0f
            ).forEach {
                it.interpolator(BounceInterpolator()).start()
            }
            AnimUtil.playTranslationY(
                listOf(start, versionCard),
                speed * 100L,
                -200f,
                0f
            ).forEachIndexed { index, objectAnimator ->
                objectAnimator.interpolator(BounceInterpolator()).startAfter((index + 1) * 100L)
            }
            AnimUtil.playTranslationY(
                listOf(home, manage, download, controller, multiplayer, setting, back),
                speed * 100L,
                -300f,
                0f
            ).forEachIndexed { index, objectAnimator ->
                objectAnimator.interpolator(BounceInterpolator()).startAfter((index + 1) * 100L)
            }
            AnimUtil.playTranslationX(
                listOf(home, manage, download, controller, multiplayer, setting, back),
                speed * 100L,
                menuOffset,
                0f
            ).forEachIndexed { index, objectAnimator ->
                objectAnimator.interpolator(BounceInterpolator()).startAfter((index + 1) * 100L)
            }
        }
    }

    fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_DENIED
        }
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            )
        ) {
            try {
                val intent = Intent()
                intent.action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                intent.putExtra(Settings.EXTRA_CHANNEL_ID, applicationInfo.uid)
                startActivity(intent)
            } catch (_: Exception) {
                val intent = Intent()
                intent.action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                intent.data = Uri.fromParts("package", packageName, null)
                startActivity(intent)
            }
        } else {
            permissionResultLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun shouldPlayVideo(): Boolean {
        return File(FCLPath.LIVE_BACKGROUND_PATH).exists()
    }

    fun setupLiveBackground() {
        if (shouldPlayVideo()) {
            binding.videoView.visibility = View.VISIBLE
            binding.videoView.setVideoPath(FCLPath.LIVE_BACKGROUND_PATH)
            binding.videoView.setOnPreparedListener {
                mediaPlayer = it
                it.isLooping = true
                setLiveBackgroundVolume()
                binding.videoView.start()
            }
            binding.videoView.setOnCompletionListener {
                binding.videoView.seekTo(0)
                binding.videoView.start()
            }
            binding.videoView.setOnErrorListener { _, _, _ ->
                mediaPlayer = null
                return@setOnErrorListener true
            }
        } else {
            mediaPlayer = null
            binding.videoView.visibility = View.GONE
            binding.videoView.stopPlayback()
        }
    }

    fun setLiveBackgroundVolume() {
        mediaPlayer?.let {
            val volume = sharedPreferences.getInt("videoBackgroundVolume", 100) / 100f
            it.setVolume(volume, volume)
        }
    }

    private fun handleModpack(intent: Intent) {
        val path = intent.getStringExtra("modpack_cache_path") ?: return
        modpackHandled = true
        val file = File(path)
        if (!file.exists()) return
        Toast.makeText(
            this,
            getString(R.string.modpack_external_detected, file.name),
            Toast.LENGTH_SHORT
        ).show()
        binding.download.isSelected = true
        val downloadUI = uiManager.downloadUI
        val page = LocalModpackPage(
            this,
            FCLPage.PAGE_ID_TEMP,
            if (::profile.isInitialized) profile else Profiles.getSelectedProfile(),
            null,
            file
        )
        downloadUI.showTempPage(page)
    }

    private fun refreshScreenSize() {
        DisplayUtil.screenWidth = binding.root.width
        DisplayUtil.screenHeight = binding.root.height
    }
}
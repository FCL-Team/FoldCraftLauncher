package com.mio.plugin

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.core.content.edit
import com.mio.datastore.appSettingsDataStore
import com.mio.manager.RendererManager
import com.tungsten.fcl.FCLApp
import com.tungsten.fclcore.util.gson.JsonUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * 插件统一管理：一次扫描已安装的插件应用（含固定包名的 FFmpeg 插件），
 * 维护启用/禁用状态（DataStore 持久化）。
 * RendererPlugin / DriverPlugin / NativeLibPlugin 共享本类的扫描结果，
 * 只保留各自的 meta-data 解析逻辑。
 */
object PluginManager {

    /** 插件类型（一个插件应用可同时声明多种类型） */
    enum class PluginType { RENDERER, DRIVER, NATIVE_LIB, FFMPEG }

    /** FFmpeg 插件为固定包名，无 meta-data 声明 */
    const val FFMPEG_PACKAGE = "net.kdt.pojavlaunch.ffmpeg"

    /** 渲染器/驱动插件的 meta-data 声明开关 */
    const val META_PLUGIN = "fclPlugin"

    /** 渲染器插件 v2（RendererPlugin-v2）的 meta-data 声明，值为 JSON 配置资源 id */
    const val META_PLUGIN_V2 = "fclPlugin_V2"

    /** 原生库插件的 meta-data 声明开关 */
    const val META_NATIVE_PLUGIN = "FCLNativePlugin"

    /** 统一插件模型（应用粒度） */
    data class PluginApp(
        val packageName: String,
        val label: String,
        val versionName: String?,
        val types: Set<PluginType>,
        val appInfo: ApplicationInfo,
        val lastUpdateTime: Long,
    ) {
        /**
         * 插件图标按需加载：只有插件管理页展示需要，启动扫描不必解析各插件 APK 的图标资源。
         */
        val icon: Drawable? by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { appInfo.loadIcon(FCLApp.getAppContext().packageManager) }.getOrNull()
        }
    }

    private const val SCAN_FLAGS = PackageManager.GET_META_DATA

    /** 插件包名缓存：启动时按缓存包名直接查询，免去全机应用扫描 */
    private const val PREF_SCAN_CACHE = "plugin_scan_packages"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 缓存校验每个进程只安排一次（校验之后新安装的插件需打开插件管理页或重启后才被识别） */
    @Volatile
    private var verifyScheduled = false

    /** 下次扫描跳过包名缓存做全量扫描（由 invalidate 置位） */
    @Volatile
    private var skipCacheOnce = false

    /** 禁用的插件包名集合（内存缓存，DataStore 持久化） */
    private val disabledPackages = MutableStateFlow<Set<String>>(emptySet())

    @Volatile
    private var disabledLoaded = false

    private var isScanInit = false

    private val scannedApps = mutableListOf<PluginApp>()
        get() {
            if (!isScanInit) {
                scan(FCLApp.getAppContext())
            }
            return field
        }

    /** 失效扫描缓存：卸载/安装在系统侧发生，进程内缓存不会自动感知，
     *  需要在合适的时机（如插件管理页回到前台）主动失效后重扫；重扫跳过包名缓存，以发现新安装的插件 */
    @Synchronized
    fun invalidate() {
        isScanInit = false
        skipCacheOnce = true
    }

    /** 已识别的全部插件应用（含已禁用，供管理页展示） */
    @Synchronized
    fun allApps(context: Context): List<PluginApp> {
        ensureDisabledLoaded(context)
        return scannedApps.toList()
    }

    /** 已识别且未禁用的插件应用，供各插件共享 */
    @Synchronized
    fun enabledApps(context: Context): List<PluginApp> {
        ensureDisabledLoaded(context)
        return scannedApps.filter { it.packageName !in disabledPackages.value }
    }

    /** 插件是否启用（同步读取内存缓存；持久化数据尚未加载完成时视为启用） */
    @JvmStatic
    fun isEnabled(context: Context, packageName: String): Boolean {
        ensureDisabledLoaded(context)
        return packageName !in disabledPackages.value
    }

    @JvmStatic
    fun setEnabled(context: Context, packageName: String, enabled: Boolean) {
        ensureDisabledLoaded(context)
        disabledPackages.update { current ->
            current.toMutableSet().apply { if (enabled) remove(packageName) else add(packageName) }
        }
        scope.launch {
            context.appSettingsDataStore.updateData { pref ->
                val disabled = pref.plugin.disabledPlugins.toMutableSet()
                if (enabled) disabled.remove(packageName) else disabled.add(packageName)
                pref.copy(plugin = pref.plugin.copy(disabledPlugins = disabled.toList()))
            }
        }
    }

    /** 失效扫描缓存并刷新全部插件列表（禁用/卸载插件后调用） */
    fun refreshAll(context: Context) {
        isScanInit = false
        refreshPlugins(context)
    }

    /** 在已扫描结果上重建各插件列表，不触发重新扫描（后台校验完成扫描后主线程调用） */
    private fun refreshPlugins(context: Context) {
        RendererManager.refresh(context)
        DriverPlugin.refresh(context)
        NativeLibPlugin.refresh(context)
    }

    /** 首次访问时同步加载持久化的禁用集合（小文件，仅一次） */
    private fun ensureDisabledLoaded(context: Context) {
        if (disabledLoaded) return
        synchronized(this) {
            if (disabledLoaded) return
            val pref = runBlocking { context.appSettingsDataStore.data.first().plugin }
            disabledPackages.value = pref.disabledPlugins.toSet()
            disabledLoaded = true
        }
    }

    @SuppressLint("QueryPermissionsNeeded")
    @Synchronized
    private fun scan(context: Context) {
        isScanInit = true
        scannedApps.clear()
        val pm = context.packageManager
        val cached = if (skipCacheOnce) null else readCachedPackages(context)
        skipCacheOnce = false
        val apps = if (cached == null) {
            // 全量探测并写入缓存
            fullScan(pm).also { writeCachedPackages(context, it.map(PluginApp::packageName)) }
        } else {
            // 缓存命中：只查询记录的插件包，已卸载的包顺带从缓存剔除
            cached.mapNotNull { collectApp(pm, it) }.also { found ->
                if (found.size != cached.size) {
                    writeCachedPackages(context, found.map(PluginApp::packageName))
                }
            }
        }
        scannedApps.addAll(apps.distinctBy { it.packageName }.sortedBy { it.label.lowercase() })
        if (cached != null) {
            scheduleCacheVerify(context)
        }
    }

    /** 全量扫描：遍历带桌面入口的已安装应用，按 meta-data 声明识别插件 */
    @SuppressLint("QueryPermissionsNeeded")
    private fun fullScan(pm: PackageManager): List<PluginApp> {
        val apps = mutableListOf<PluginApp>()
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN), SCAN_FLAGS).forEach { resolved ->
            val info = resolved.activityInfo?.applicationInfo ?: return@forEach
            if (info.flags and ApplicationInfo.FLAG_SYSTEM != 0) return@forEach
            val metaData = info.metaData ?: return@forEach
            val isPlugin = metaData.getBoolean(META_PLUGIN, false) ||
                    metaData.getBoolean(META_NATIVE_PLUGIN, false) ||
                    metaData.containsKey(META_PLUGIN_V2)
            if (!isPlugin) return@forEach
            buildApp(pm, info)?.let { apps.add(it) }
        }
        // FFmpeg 插件：固定包名、无 meta-data 声明，单独探测
        try {
            buildApp(pm, pm.getApplicationInfo(FFMPEG_PACKAGE, 0))?.let { apps.add(it) }
        } catch (_: PackageManager.NameNotFoundException) {
        }
        return apps
    }

    /** 按包名取插件应用（缓存路径）：包已卸载或不再是插件时返回 null */
    private fun collectApp(pm: PackageManager, packageName: String): PluginApp? {
        val info = runCatching { pm.getApplicationInfo(packageName, SCAN_FLAGS) }.getOrNull() ?: return null
        // 与 fullScan 保持一致：FFmpeg 插件按固定包名单独识别，不受系统应用过滤影响
        if (packageName != FFMPEG_PACKAGE && info.flags and ApplicationInfo.FLAG_SYSTEM != 0) return null
        return buildApp(pm, info)
    }

    /** 读取插件包名缓存；null 表示缓存不可用（从未扫描过或已损坏），需要全量扫描 */
    private fun readCachedPackages(context: Context): List<String>? {
        val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        if (!prefs.contains(PREF_SCAN_CACHE)) return null
        val raw = prefs.getString(PREF_SCAN_CACHE, null) ?: return null
        return runCatching { JsonUtils.GSON.fromJson(raw, Array<String>::class.java)?.toList() }.getOrNull()
    }

    private fun writeCachedPackages(context: Context, packages: Collection<String>) {
        context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit {
            putString(PREF_SCAN_CACHE, JsonUtils.GSON.toJson(packages.toList()))
        }
    }

    /**
     * 缓存路径下安排一次后台全量校验：发现插件安装/卸载时更新缓存并重建插件列表，
     * 使新安装的插件不必等到打开插件管理页才被识别。延迟执行，避开启动流程。
     */
    private fun scheduleCacheVerify(context: Context) {
        if (verifyScheduled) return
        verifyScheduled = true
        scope.launch {
            delay(2000)
            val pm = context.packageManager
            val foundPackages = fullScan(pm).map { it.packageName }.toSet()
            val currentPackages = synchronized(this@PluginManager) {
                scannedApps.map { it.packageName }.toSet()
            }
            if (foundPackages == currentPackages) return@launch
            writeCachedPackages(context, foundPackages)
            // 后台按新缓存重扫，主线程只重建插件列表，避免启动后主线程做包查询
            scan(context)
            withContext(Dispatchers.Main) {
                refreshPlugins(context)
            }
        }
    }

    /** 无有效类型声明的包（如仅声明了 fclPlugin 但未提供任何插件内容）返回 null */
    private fun buildApp(pm: PackageManager, info: ApplicationInfo): PluginApp? {
        val types = buildSet {
            val metaData = info.metaData
            if (info.packageName == FFMPEG_PACKAGE) {
                add(PluginType.FFMPEG)
            } else {
                if (metaData?.getString("renderer") != null ||
                    metaData?.containsKey(META_PLUGIN_V2) == true
                ) add(PluginType.RENDERER)
                if (metaData?.getString("driver") != null) add(PluginType.DRIVER)
                if (metaData?.getBoolean(
                        META_NATIVE_PLUGIN,
                        false
                    ) == true
                ) add(PluginType.NATIVE_LIB)
            }
        }
        if (types.isEmpty()) return null
        val packageName = info.packageName
        val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(packageName)
        val packageInfo = runCatching { pm.getPackageInfo(packageName, 0) }.getOrNull()
        return PluginApp(
            packageName,
            label,
            packageInfo?.versionName,
            types,
            info,
            packageInfo?.lastUpdateTime ?: 0L
        )
    }
}

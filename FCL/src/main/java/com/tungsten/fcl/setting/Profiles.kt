package com.tungsten.fcl.setting

import com.tungsten.fcl.FCLApp
import com.tungsten.fcl.R
import com.tungsten.fcl.util.StartupTimer
import com.tungsten.fcl.util.WeakListenerHolder
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.event.EventBus
import com.tungsten.fclcore.event.RefreshedVersionsEvent
import com.tungsten.fclcore.fakefx.collections.FXCollections
import java.io.File
import java.util.TreeMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object Profiles {
    /**
     * True if [.init] hasn't been called.
     */
    private var initialized = false
    private var isFirstRefresh = true
    /**
     * Called when it's ready to load profiles from [ConfigHolder.config].
     */
    private val holder = WeakListenerHolder()
    /** Profile 列表（Repository 单例，修改统一走 addProfile/removeProfile 以触发保存与选中项校验） */
    @JvmStatic
    val profiles = mutableListOf<Profile>()
    private val _selectedProfile = MutableStateFlow<Profile?>(null)
    /** 当前选中的 Profile（Repository 单例状态，Java 侧访问 getSelectedProfileFlow()） */
    @get:JvmName("getSelectedProfileFlow")
    @JvmStatic
    val selectedProfile: StateFlow<Profile?> = _selectedProfile.asStateFlow()
    /** 选中 Profile 变化的监听者（setter 同步通知，调用线程即回调线程） */
    private val selectedProfileListeners = mutableListOf<Runnable>()
    private val _selectedVersion = MutableStateFlow<String?>(null)
    /** 当前选中 Profile 的选中版本（Repository 单例状态，Java 侧访问 getSelectedVersionFlow()） */
    @get:JvmName("getSelectedVersionFlow")
    @JvmStatic
    val selectedVersion: StateFlow<String?> = _selectedVersion.asStateFlow()
    private var selectedVersionProfile: Profile? = null
    private var selectedVersionListener: Runnable? = null
    private val _versionsRefreshed = MutableStateFlow(0)
    /**
     * 选中 Profile 的版本列表刷新信号（tick）：RefreshedVersionsEvent 的响应式出口，
     * 页面/ViewModel collect 此流即可在版本数据变化时自动重载，无需注册监听器
     */
    @get:JvmName("getVersionsRefreshedFlow")
    val versionsRefreshed: StateFlow<Int> = _versionsRefreshed.asStateFlow()

    /** 添加 Profile（触发配置保存、默认补全与选中项校验） */
    @JvmStatic
    fun addProfile(profile: Profile) {
        registerProfileSave(profile)
        profiles.add(profile)
        onProfilesChanged()
    }

    /** 移除 Profile（触发配置保存、默认补全与选中项校验） */
    @JvmStatic
    fun removeProfile(profile: Profile) {
        profiles.remove(profile)
        onProfilesChanged()
    }

    private fun onProfilesChanged() {
        updateProfileStorages()
        checkProfiles()
        // 列表变化时校验选中项仍在列表中（原 fakefx 列表监听逻辑）
        val current = _selectedProfile.value
        if (current != null && !profiles.contains(current)) {
            setSelectedProfileInternal(profiles[0])
        }
    }

    private fun checkProfiles() {
        if (profiles.isEmpty()) {
            val current = Profile(
                FCLApp.getAppContext().getString(R.string.profile_shared),
                File(FCLPath.SHARED_COMMON_DIR),
                VersionSetting(),
                null
            )
            val home = Profile(
                FCLApp.getAppContext().getString(R.string.profile_private),
                File(FCLPath.PRIVATE_COMMON_DIR)
            )
            registerProfileSave(current)
            registerProfileSave(home)
            profiles.addAll(listOf(current, home))
        }
    }

    /** 字段变化（全局设置/选中版本/目录/名称）时触发配置保存 */
    private fun registerProfileSave(profile: Profile) {
        profile.onChanged = { updateProfileStorages() }
    }

    private fun updateProfileStorages() {
        // don't update the underlying storage before data loading is completed
        // otherwise it might cause data loss
        if (!initialized) return
        // update storage
        val newConfigurations = TreeMap<String, Profile>()
        for (profile in profiles) {
            newConfigurations[profile.name] = profile
        }
        ConfigHolder.config().configurations.value =
            FXCollections.observableMap(newConfigurations)
    }

    @JvmStatic
    fun init() {
        if (initialized) return

        StartupTimer.mark("Profiles.init.begin")
        val names = HashSet<String>()
        ConfigHolder.config().configurations.forEach { (name, profile) ->
            if (!names.add(name)) return@forEach
            profile.name = name
            registerProfileSave(profile)
            profiles.add(profile)
        }
        checkProfiles()
        StartupTimer.mark("Profiles.init.configs ${profiles.size} profiles")

        initialized = true
        val profile =
            profiles.find { it.name == ConfigHolder.config().selectedProfile } ?: profiles[0]
        // 选中版本绑定与 versionsRefreshed tick 由刷新事件驱动：先注册监听再触发后台加载，
        // 避免启动阶段等待版本列表解析完成
        setSelectedProfileInternal(profile)
        holder.add(
            EventBus.EVENT_BUS.channel(RefreshedVersionsEvent::class.java)
                .registerWeak { event ->
                    val profile = _selectedProfile.value ?: return@registerWeak
                    if (profile.repository === event!!.getSource()) {
                        StartupTimer.mark(
                            "Profiles.versionsLoaded ${profile.repository.versionCount} versions"
                        )
                        bindSelectedVersion(profile)
                        _versionsRefreshed.value += 1
                    }
                }
        )
        isFirstRefresh = false
        profile.repository.refreshVersionsAsync().start()
        StartupTimer.mark("Profiles.init.end (versions load requested)")
    }

    /** 设置选中 Profile（统一走校验、保存与版本绑定逻辑，同步通知监听者） */
    private fun setSelectedProfileInternal(profile: Profile) {
        if (_selectedProfile.value === profile) return
        _selectedProfile.value = profile
        if (!initialized) return
        if (!profiles.contains(profile)) {
            _selectedProfile.value = profiles[0]
        } else {
            ConfigHolder.config().selectedProfile = profile.name
            profile.gameDir.resolve(".nomedia").let {
                if (!it.exists()) {
                    runCatching {
                        it.parentFile?.mkdirs()
                        it.createNewFile()
                    }
                }
            }
            if (profile.repository.isLoaded) {
                bindSelectedVersion(profile)
            } else {
                unbindSelectedVersion()
                // bind when repository was reloaded.
//                    profile.repository.refreshVersionsAsync().start()
            }
        }
        // 复制后遍历：回调内可能增删监听，避免并发修改
        selectedProfileListeners.toList().forEach { listener -> listener.run() }
        // 仅未加载版本的 Profile 切换时才刷新（refreshVersions 会清空解析/jar 缓存，
        // 已加载的 Profile 保留缓存以加快切换；版本变化由刷新事件与手动刷新驱动）
        if (!isFirstRefresh && !profile.repository.isLoaded) {
            profile.repository.refreshVersionsAsync().start()
        }
    }

    @JvmStatic
    fun getSelectedProfile(): Profile {
        checkProfiles()
        return _selectedProfile.value ?: profiles[0]
    }

    @JvmStatic
    fun setSelectedProfile(profile: Profile) {
        setSelectedProfileInternal(profile)
    }

    /** 注册选中 Profile 变化监听（Java 友好，内部基于 StateFlow collect） */
    @JvmStatic
    fun addSelectedProfileListener(listener: Runnable) {
        selectedProfileListeners.add(listener)
    }

    @JvmStatic
    fun removeSelectedProfileListener(listener: Runnable) {
        selectedProfileListeners.remove(listener)
    }

    /** 跟随指定 Profile 的版本属性（原 fakefx bind 语义） */
    private fun bindSelectedVersion(profile: Profile) {
        selectedVersionProfile?.let { old ->
            selectedVersionListener?.let { old.removeSelectedVersionListener(it) }
        }
        val listener = Runnable {
            _selectedVersion.value = profile.selectedVersion
        }
        selectedVersionListener = listener
        selectedVersionProfile = profile
        profile.addSelectedVersionListener(listener)
        _selectedVersion.value = profile.selectedVersion
    }

    private fun unbindSelectedVersion() {
        selectedVersionProfile?.let { old ->
            selectedVersionListener?.let { old.removeSelectedVersionListener(it) }
        }
        selectedVersionProfile = null
        selectedVersionListener = null
        _selectedVersion.value = null
    }

    // Guaranteed that the repository is loaded.
    @JvmStatic
    fun getSelectedVersion(): String? {
        return _selectedVersion.value
    }

}

package com.tungsten.fcl.ui.download.common

import androidx.lifecycle.ViewModel
import com.tungsten.fclcore.mod.RemoteMod
import com.tungsten.fclcore.mod.RemoteModRepository

/**
 * 下载页搜索状态：挂 Activity 的 ViewModelStore。
 *
 * Activity 因配置变化重建时本 ViewModel 保留，其中的 adapter 缓存引用宿主 Activity，
 * 需在宿主销毁时经 [releaseAdapters] 释放，其余字段均为可跨重建保留的数据。
 * 共享下载页在 5 个模式（Mod/整合包/资源包/世界/光影）间切换时，
 * 各模式的搜索条件与结果按页面 id 分别保存，切回时直接恢复，
 * 不重新搜索、不重新加载图片。
 */
class DownloadSearchViewModel : ViewModel() {

    /** 单个下载模式（按页面 id 区分）的搜索状态 */
    class State {
        @JvmField
        var searchFilter: String = ""
        @JvmField
        var userGameVersion: String? = null
        /** 分类筛选：本地化模式为 DownloadCategory（统一表），世界模式为 RemoteModRepository.Category（CF 原生树） */
        @JvmField
        var category: Any? = null
        @JvmField
        var sortType: RemoteModRepository.SortType = RemoteModRepository.SortType.POPULARITY
        @JvmField
        var pageOffset: Int = 0
        /** 下载源名称（Modrinth/CurseForge，仅 Localized 模式） */
        @JvmField
        var source: String? = null
        @JvmField
        var result: ArrayList<RemoteMod>? = null
        @JvmField
        var pageCount: Int = -1
        /** 搜索进行中（发起置位；落地/失败/过期丢弃复位，恢复时据此等待在途回调而不重搜） */
        @JvmField
        var loading: Boolean = false
        /** 最近一次搜索的请求序号：只有最新请求允许写回状态与界面 */
        @JvmField
        var searchRequestId: Int = 0
        /** 上次搜索失败（恢复时据此直接渲染失败态与重试入口而不重搜） */
        @JvmField
        var failed: Boolean = false
        /** Mod 模式的加载器筛选位置 */
        @JvmField
        var modLoaderPosition: Int = 0
        /** 该模式的列表 adapter（切换模式时复用，避免重建列表重播 item 动画） */
        @JvmField
        var adapter: RemoteModListAdapter? = null
    }

    private val states = HashMap<Int, State>()

    fun getState(pageId: Int): State = states.getOrPut(pageId) { State() }

    /**
     * 丢弃各模式缓存的列表 adapter。adapter 持有宿主 Activity 与页面视图，
     * 而 Activity 因配置变化重建时本 ViewModel 随 ViewModelStore 保留，不能继续持有已销毁的实例；
     * 搜索结果仍保留，重建后的页面按结果重新创建 adapter。
     */
    fun releaseAdapters() {
        states.values.forEach { it.adapter = null }
    }
}

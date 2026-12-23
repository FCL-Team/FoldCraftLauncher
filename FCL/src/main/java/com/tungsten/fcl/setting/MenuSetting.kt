package com.tungsten.fcl.setting

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.annotations.JsonAdapter
import com.tungsten.fcl.control.GestureMode
import com.tungsten.fcl.control.MouseMoveMode
import com.tungsten.fclauncher.keycodes.FCLKeycodes
import java.lang.reflect.Type

/**
 * 游戏内菜单设置数据模型。
 *
 * 使用普通类型字段替代原 fakefx property，属性变化通过 [addOnChangeListener] 通知
 * （用于自动保存与页面刷新），不再依赖 fakefx 监听机制。
 */
@JsonAdapter(MenuSetting.Serializer::class)
class MenuSetting {
    var isAutoFit: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var autoFitDist: Int = 0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isLockMenuView: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isHideMenuView: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isShowFps: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isShowMemory: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isDisableSoftKeyAdjust: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isImeMagnifierAutoShow: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 启动时显示遮罩背景与进度圈（关闭后游戏画面自首帧直接显示） */
    var isShowLaunchProgress: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isShowLog: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isAutoShowLog: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isPerformanceMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 游戏运行时请求系统切到同分辨率最高刷新率档位（关闭则回落系统自适应刷新） */
    var isRequestMaxRefreshRate: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var menuPositionX: Double = 0.5
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var menuPositionY: Double = 0.5
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isDisableGesture: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var gestureMode: GestureMode = GestureMode.BUILD
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isDisableLeftTouch: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isEnableGyroscope: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isInvertGyroscopeX: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isInvertGyroscopeY: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var gyroscopeSensitivityX: Int = 10
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var gyroscopeSensitivityY: Int = 10
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isSlideAcceleration: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isDistanceAcceleration: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 触控板与按键指针跟随是否可同时控制视角，关闭时先开始拖动的一方独占 */
    var isSimultaneousViewControl: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var mouseMoveMode: MouseMoveMode = MouseMoveMode.CLICK
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var itemBarWidth: Int = 0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var itemBarHeight: Int = 0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var windowScale: Double = 1.0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var cursorOffset: Double = 0.0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 强制游戏以固定分辨率运行（游戏内菜单实时修改），开启后 windowScale 不参与窗口尺寸计算 */
    var isForceResolution: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var forceResolutionWidth: Int = 1920
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var forceResolutionHeight: Int = 1080
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var mouseSensitivity: Double = 1.0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var mouseSensitivityCursor: Double = 2.0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var mouseSize: Int = 15
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var mouseOffsetX: Int = 0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var mouseOffsetY: Int = 0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var isPhysicalMouseMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var gamepadDeadzone: Double = 1.0
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 游戏内控件整体不透明度（百分比 10–100） */
    var controlsOpacity: Int = 100
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    companion object {
        /** 快捷键修饰键编码：与修饰键选择器（无/Shift/Ctrl/Alt）的下标一致 */
        const val HOTKEY_MOD_NONE = 0
        const val HOTKEY_MOD_SHIFT = 1
        const val HOTKEY_MOD_CTRL = 2
        const val HOTKEY_MOD_ALT = 3

        /** 触摸点击判定默认值：最短按压时长（ms） */
        const val DEFAULT_TOUCH_CLICK_MIN_MS = 0

        /** 触摸点击判定默认值：最长按压时长（ms） */
        const val DEFAULT_TOUCH_CLICK_MAX_MS = 150

        /** 触摸点击判定默认值：水平位移容差（dp） */
        const val DEFAULT_TOUCH_CLICK_TOLERANCE_X_DP = 8

        /** 触摸点击判定默认值：垂直位移容差（dp） */
        const val DEFAULT_TOUCH_CLICK_TOLERANCE_Y_DP = 8

        /** 触摸点击判定最短按压时长的可调范围（ms） */
        val TOUCH_CLICK_MIN_MS_RANGE = 0..200

        /** 触摸点击判定最长按压时长的可调范围（ms） */
        val TOUCH_CLICK_MAX_MS_RANGE = 30..350

        /** 触摸点击判定位移容差的可调范围（dp） */
        val TOUCH_CLICK_TOLERANCE_DP_RANGE = 0..30
    }

    /** 指针捕获/释放切换快捷键（FCLKeycodes），0 表示未设置；配合修饰键使用 */
    var capturePointerKey: Int = FCLKeycodes.KEY_F8
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var capturePointerModifier: Int = HOTKEY_MOD_NONE
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 输入法呼出/隐藏切换快捷键，默认右 Shift+Enter */
    var imeToggleKey: Int = FCLKeycodes.KEY_ENTER
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    var imeToggleModifier: Int = HOTKEY_MOD_SHIFT
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 编辑吸附仅对齐相邻按键（关闭时同边与邻接全量吸附） */
    var isSnapAdjacentOnly: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changed()
        }

    /** 触摸点击判定的最短按压时长（ms），用于过滤过短误触；不得大于最长按压时长 */
    var touchClickMinMs: Int = DEFAULT_TOUCH_CLICK_MIN_MS
        set(value) {
            val duration = value.coerceIn(TOUCH_CLICK_MIN_MS_RANGE)
            if (field == duration) return
            field = duration
            if (touchClickMaxMs < duration) {
                touchClickMaxMs = duration
            }
            changed()
        }

    /** 触摸点击判定的最长按压时长（ms），超过即视为按住而非点击；不得小于最短按压时长 */
    var touchClickMaxMs: Int = DEFAULT_TOUCH_CLICK_MAX_MS
        set(value) {
            val duration = value.coerceIn(TOUCH_CLICK_MAX_MS_RANGE)
            if (field == duration) return
            field = duration
            if (touchClickMinMs > duration) {
                touchClickMinMs = duration
            }
            changed()
        }

    /** 触摸点击判定的水平位移容差（dp） */
    var touchClickToleranceXDp: Int = DEFAULT_TOUCH_CLICK_TOLERANCE_X_DP
        set(value) {
            val tolerance = value.coerceIn(TOUCH_CLICK_TOLERANCE_DP_RANGE)
            if (field == tolerance) return
            field = tolerance
            changed()
        }

    /** 触摸点击判定的垂直位移容差（dp） */
    var touchClickToleranceYDp: Int = DEFAULT_TOUCH_CLICK_TOLERANCE_Y_DP
        set(value) {
            val tolerance = value.coerceIn(TOUCH_CLICK_TOLERANCE_DP_RANGE)
            if (field == tolerance) return
            field = tolerance
            changed()
        }

    private val changeListeners = mutableListOf<Runnable>()

    /** 注册属性变化监听（替代原 fakefx property 监听，用于自动保存与页面刷新） */
    fun addOnChangeListener(listener: Runnable) {
        changeListeners.add(listener)
    }

    fun removeOnChangeListener(listener: Runnable) {
        changeListeners.remove(listener)
    }

    private fun changed() {
        // 复制后遍历：回调内可能增删监听，避免并发修改
        changeListeners.toList().forEach { it.run() }
    }

    class Serializer : JsonSerializer<MenuSetting?>, JsonDeserializer<MenuSetting?> {
        override fun serialize(
            src: MenuSetting?,
            typeOfSrc: Type,
            context: JsonSerializationContext
        ): JsonElement {
            if (src == null) return JsonNull.INSTANCE
            return JsonObject().apply {
                addProperty("autoFit", src.isAutoFit)
                addProperty("autoFitDist", src.autoFitDist)
                addProperty("lockMenuView", src.isLockMenuView)
                addProperty("hideMenuView", src.isHideMenuView)
                addProperty("showFps", src.isShowFps)
                addProperty("showMemory", src.isShowMemory)
                addProperty("disableSoftKeyAdjust", src.isDisableSoftKeyAdjust)
                addProperty("imeMagnifierAutoShow", src.isImeMagnifierAutoShow)
                addProperty("showLaunchProgress", src.isShowLaunchProgress)
                addProperty("showLog", src.isShowLog)
                addProperty("autoShowLog", src.isAutoShowLog)
                addProperty("performanceMode", src.isPerformanceMode)
                addProperty("requestMaxRefreshRate", src.isRequestMaxRefreshRate)
                addProperty("menuPositionX", src.menuPositionX)
                addProperty("menuPositionY", src.menuPositionY)
                addProperty("disableGesture", src.isDisableGesture)
                addProperty("gestureMode", src.gestureMode.id)
                addProperty("disableLeftTouch", src.isDisableLeftTouch)
                addProperty("enableGyroscope", src.isEnableGyroscope)
                addProperty("invertGyroscopeX", src.isInvertGyroscopeX)
                addProperty("invertGyroscopeY", src.isInvertGyroscopeY)
                addProperty("gyroscopeSensitivityX", src.gyroscopeSensitivityX)
                addProperty("gyroscopeSensitivityY", src.gyroscopeSensitivityY)
                addProperty("slideAcceleration", src.isSlideAcceleration)
                addProperty("distanceAcceleration", src.isDistanceAcceleration)
                addProperty("simultaneousViewControl", src.isSimultaneousViewControl)
                addProperty("mouseMoveMode", src.mouseMoveMode.id)
                addProperty("mouseSensitivity", src.mouseSensitivity)
                addProperty("mouseSensitivityCursor", src.mouseSensitivityCursor)
                addProperty("mouseSize", src.mouseSize)
                addProperty("mouseOffsetX", src.mouseOffsetX)
                addProperty("mouseOffsetY", src.mouseOffsetY)
                addProperty("physicalMouseMode", src.isPhysicalMouseMode)
                addProperty("itemBarWidth", src.itemBarWidth)
                addProperty("itemBarHeight", src.itemBarHeight)
                addProperty("windowScale", src.windowScale)
                addProperty("cursorOffset", src.cursorOffset)
                addProperty("forceResolution", src.isForceResolution)
                addProperty("forceResolutionWidth", src.forceResolutionWidth)
                addProperty("forceResolutionHeight", src.forceResolutionHeight)
                addProperty("gamepadDeadzone", src.gamepadDeadzone)
                addProperty("controlsOpacity", src.controlsOpacity)
                addProperty("snapAdjacentOnly", src.isSnapAdjacentOnly)
                addProperty("touchClickMinMs", src.touchClickMinMs)
                addProperty("touchClickMaxMs", src.touchClickMaxMs)
                addProperty("touchClickToleranceXDp", src.touchClickToleranceXDp)
                addProperty("touchClickToleranceYDp", src.touchClickToleranceYDp)
                addProperty("capturePointerKey", src.capturePointerKey)
                addProperty("capturePointerModifier", src.capturePointerModifier)
                addProperty("imeToggleKey", src.imeToggleKey)
                addProperty("imeToggleModifier", src.imeToggleModifier)
            }
        }

        @Throws(JsonParseException::class)
        override fun deserialize(
            json: JsonElement,
            typeOfT: Type,
            context: JsonDeserializationContext
        ): MenuSetting? {
            if (json === JsonNull.INSTANCE || json !is JsonObject) return null
            return MenuSetting().also { ms ->
                ms.isAutoFit = json["autoFit"]?.asBoolean ?: true
                ms.autoFitDist = json["autoFitDist"]?.asInt ?: 0
                ms.isLockMenuView = json["lockMenuView"]?.asBoolean ?: false
                ms.isHideMenuView = json["hideMenuView"]?.asBoolean ?: false
                ms.isShowFps = json["showFps"]?.asBoolean ?: false
                ms.isShowMemory = json["showMemory"]?.asBoolean ?: false
                ms.isDisableSoftKeyAdjust = json["disableSoftKeyAdjust"]?.asBoolean ?: false
                ms.isImeMagnifierAutoShow = json["imeMagnifierAutoShow"]?.asBoolean ?: true
                ms.isShowLaunchProgress = json["showLaunchProgress"]?.asBoolean ?: true
                ms.isShowLog = json["showLog"]?.asBoolean ?: false
                ms.isAutoShowLog = json["autoShowLog"]?.asBoolean ?: false
                ms.isPerformanceMode = json["performanceMode"]?.asBoolean ?: false
                ms.isRequestMaxRefreshRate = json["requestMaxRefreshRate"]?.asBoolean ?: true
                ms.menuPositionX = json["menuPositionX"]?.asDouble ?: 0.5
                ms.menuPositionY = json["menuPositionY"]?.asDouble ?: 0.5
                ms.isDisableGesture = json["disableGesture"]?.asBoolean ?: false
                ms.gestureMode = GestureMode.getById(json["gestureMode"]?.asInt ?: 0)
                ms.isDisableLeftTouch = json["disableLeftTouch"]?.asBoolean ?: false
                ms.isEnableGyroscope = json["enableGyroscope"]?.asBoolean ?: false
                // 旧版本单开关同时反转双轴，迁移为独立开关时回落旧值
                ms.isInvertGyroscopeX =
                    json["invertGyroscopeX"]?.asBoolean ?: json["invertGyroscope"]?.asBoolean ?: false
                ms.isInvertGyroscopeY =
                    json["invertGyroscopeY"]?.asBoolean ?: json["invertGyroscope"]?.asBoolean ?: false
                // 旧版本横向纵向共用一个灵敏度，迁移时回落旧值
                ms.gyroscopeSensitivityX =
                    json["gyroscopeSensitivityX"]?.asInt ?: json["gyroscopeSensitivity"]?.asInt ?: 10
                ms.gyroscopeSensitivityY =
                    json["gyroscopeSensitivityY"]?.asInt ?: json["gyroscopeSensitivity"]?.asInt ?: 10
                ms.isSlideAcceleration = json["slideAcceleration"]?.asBoolean ?: false
                ms.isDistanceAcceleration = json["distanceAcceleration"]?.asBoolean ?: false
                ms.isSimultaneousViewControl =
                    json["simultaneousViewControl"]?.asBoolean ?: false
                ms.mouseMoveMode = MouseMoveMode.getById(json["mouseMoveMode"]?.asInt ?: 0)
                ms.mouseSensitivity = json["mouseSensitivity"]?.asDouble ?: 1.0
                ms.mouseSensitivityCursor = json["mouseSensitivityCursor"]?.asDouble ?: 2.0
                ms.mouseSize = json["mouseSize"]?.asInt ?: 15
                ms.mouseOffsetX = json["mouseOffsetX"]?.asInt ?: 0
                ms.mouseOffsetY = json["mouseOffsetY"]?.asInt ?: 0
                ms.isPhysicalMouseMode = json["physicalMouseMode"]?.asBoolean ?: false
                ms.itemBarWidth = json["itemBarWidth"]?.asInt ?: 0
                ms.itemBarHeight = json["itemBarHeight"]?.asInt ?: 0
                ms.windowScale = json["windowScale"]?.asDouble ?: 1.0
                ms.cursorOffset = json["cursorOffset"]?.asDouble ?: 0.0
                ms.isForceResolution = json["forceResolution"]?.asBoolean ?: false
                ms.forceResolutionWidth = json["forceResolutionWidth"]?.asInt ?: 1920
                ms.forceResolutionHeight = json["forceResolutionHeight"]?.asInt ?: 1080
                ms.gamepadDeadzone = json["gamepadDeadzone"]?.asDouble ?: 0.2
                ms.controlsOpacity = json["controlsOpacity"]?.asInt ?: 100
                ms.isSnapAdjacentOnly = json["snapAdjacentOnly"]?.asBoolean ?: false
                ms.touchClickMinMs = json["touchClickMinMs"]?.asInt ?: DEFAULT_TOUCH_CLICK_MIN_MS
                ms.touchClickMaxMs = json["touchClickMaxMs"]?.asInt ?: DEFAULT_TOUCH_CLICK_MAX_MS
                ms.touchClickToleranceXDp =
                    json["touchClickToleranceXDp"]?.asInt ?: DEFAULT_TOUCH_CLICK_TOLERANCE_X_DP
                ms.touchClickToleranceYDp =
                    json["touchClickToleranceYDp"]?.asInt ?: DEFAULT_TOUCH_CLICK_TOLERANCE_Y_DP
                ms.capturePointerKey = json["capturePointerKey"]?.asInt ?: FCLKeycodes.KEY_F8
                ms.capturePointerModifier = json["capturePointerModifier"]?.asInt ?: HOTKEY_MOD_NONE
                ms.imeToggleKey = json["imeToggleKey"]?.asInt ?: FCLKeycodes.KEY_ENTER
                ms.imeToggleModifier = json["imeToggleModifier"]?.asInt ?: HOTKEY_MOD_SHIFT
            }
        }
    }
}

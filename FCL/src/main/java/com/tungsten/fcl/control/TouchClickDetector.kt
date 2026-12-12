package com.tungsten.fcl.control

import android.content.Context
import com.tungsten.fcl.setting.MenuSetting
import com.tungsten.fcllibrary.util.ConvertUtils
import kotlin.math.abs

/**
 * 触摸点击判定：按 [MenuSetting] 中可配置的按压时长与位移容差判断一次触摸是否构成点击。
 *
 * 按压时长须落在最小值与最大值之间，横纵位移须分别不超过对应容差。
 */
object TouchClickDetector {

    @JvmStatic
    fun isClick(
        setting: MenuSetting,
        context: Context,
        elapsedMs: Long,
        deltaX: Float,
        deltaY: Float,
    ): Boolean {
        val minMs = setting.touchClickMinMs.coerceAtLeast(0)
        val maxMs = setting.touchClickMaxMs.coerceAtLeast(0)
        // 最小值大于最大值时以最大值为准，避免该手势永远不成立
        val lower = minMs.coerceAtMost(maxMs)
        if (elapsedMs < lower || elapsedMs > maxMs) {
            return false
        }
        return abs(deltaX) <= toleranceXPx(setting, context) &&
                abs(deltaY) <= toleranceYPx(setting, context)
    }

    /** 水平位移容差（像素） */
    @JvmStatic
    fun toleranceXPx(setting: MenuSetting, context: Context): Float =
        ConvertUtils.dip2px(
            context,
            setting.touchClickToleranceXDp.coerceAtLeast(0).toFloat()
        ).toFloat()

    /** 垂直位移容差（像素） */
    @JvmStatic
    fun toleranceYPx(setting: MenuSetting, context: Context): Float =
        ConvertUtils.dip2px(
            context,
            setting.touchClickToleranceYDp.coerceAtLeast(0).toFloat()
        ).toFloat()
}

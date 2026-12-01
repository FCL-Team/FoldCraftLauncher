package com.tungsten.fcllibrary.util

import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.content.res.Configuration

/**
 * 应用内 UI 缩放：按用户选择的档位覆盖 context 的 densityDpi，全部 dp/sp 尺寸随之等比缩放。
 * 默认 100% 时不做任何包装（opt-in），未调整设置的设备保持系统原生显示效果。
 */
object UiScale {

    /** 可选缩放档位（百分比） */
    @JvmField
    val SCALES = intArrayOf(75, 100, 125, 150, 175, 200)

    private const val KEY = "uiScale"

    @JvmStatic
    fun getScale(context: Context): Int =
        context.getSharedPreferences("launcher", MODE_PRIVATE).getInt(KEY, 100)

    @JvmStatic
    fun setScale(context: Context, scale: Int) {
        context.getSharedPreferences("launcher", MODE_PRIVATE).edit().putInt(KEY, scale).apply()
    }

    /** 档位在 [SCALES] 中的位置，未知值回退到 100% 档 */
    @JvmStatic
    fun positionOf(scale: Int): Int =
        SCALES.indexOf(scale).takeIf { it >= 0 } ?: SCALES.indexOf(100)

    /** 按设置包装 context，覆盖 densityDpi；100% 时原样返回 */
    @JvmStatic
    fun wrap(context: Context): Context {
        val scale = getScale(context)
        if (scale == 100) return context
        val config = Configuration(context.resources.configuration)
        config.densityDpi =
            (context.resources.displayMetrics.densityDpi * scale / 100f + 0.5f).toInt()
        return context.createConfigurationContext(config)
    }
}

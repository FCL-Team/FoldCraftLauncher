package com.mio.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.view.View
import java.io.File
import java.util.Optional

class ImageUtil {
    companion object {
        @JvmStatic
        fun getSize(path: String): Pair<Int, Int> {
            val options = BitmapFactory.Options()
            options.inJustDecodeBounds = true
            BitmapFactory.decodeFile(path, options)
            return Pair(options.outWidth, options.outHeight)
        }

        @JvmStatic
        fun getBitmapMemorySize(path: String): Long {
            val size = getSize(path)
            return size.first * size.second * 4L
        }

        @JvmStatic
        fun load(path: String): Optional<Bitmap> {
            if (!File(path).exists() or (getBitmapMemorySize(path) > 104857600)) {
                return Optional.empty<Bitmap>()
            }
            return Optional.ofNullable(BitmapFactory.decodeFile(path))
        }

        /**
         * 按最小分辨率约束解码图片：在不低于 [minWidth] x [minHeight] 的前提下做 2 的幂降采样，
         * 避免分辨率远超屏幕的背景图按原尺寸解码与上传纹理。
         */
        @JvmStatic
        fun loadScaled(path: String, minWidth: Int, minHeight: Int): Optional<Bitmap> {
            if (!File(path).exists()) return Optional.empty()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return Optional.empty()
            // 约束至少为 1：为 0 时循环条件恒真，sample 会溢出为 0 后除零
            val minW = minWidth.coerceAtLeast(1)
            val minH = minHeight.coerceAtLeast(1)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= minW && bounds.outHeight / (sample * 2) >= minH) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return Optional.ofNullable(BitmapFactory.decodeFile(path, options))
        }

        @JvmStatic
        fun loadInto(view: View, drawable: Drawable) {
            // 派生独立实例：多个视图共享同一 Drawable 实例时 setBounds 会互相覆盖
            // （共享的底层 bitmap 数据只读，不受影响）
            val source = drawable.constantState?.newDrawable() ?: drawable
            view.background = CenterCropDrawable(source)
        }
    }
}
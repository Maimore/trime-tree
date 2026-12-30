/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.osfans.trime.R

/**
 * View 侧 M3 色。动态取色开启且系统色板给出合理亮度时跟随系统，否则回到 values 里的基线色。
 * 部分 ROM 没有填充 system_neutral 色板（取到纯黑），所以每次取值都要校验亮度。
 */
object M3Colors {
    private fun night(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    private fun pick(
        context: Context,
        @ColorRes fallback: Int,
        sysRes: Int,
        minLuminance: Float,
        maxLuminance: Float,
    ): Int {
        val base = ContextCompat.getColor(context, fallback)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return base
        if (!isDynamicColorEnabled(context)) return base
        val dynamic = runCatching { context.getColor(sysRes) }.getOrNull() ?: return base
        if (Color.alpha(dynamic) != 255) return base
        return if (ColorUtils.calculateLuminance(dynamic) in minLuminance..maxLuminance) dynamic else base
    }

    /** M3 surfaceContainerHigh：弹窗卡片底（浅色 tone92 / 深色 tone17）。 */
    fun containerHigh(context: Context): Int =
        if (night(context)) {
            pick(context, R.color.m3_surface_container_high, android.R.color.system_neutral1_200, 0f, 0.25f)
        } else {
            pick(context, R.color.m3_surface_container_high, android.R.color.system_neutral1_900, 0.75f, 1f)
        }

    /** M3 surfaceContainer：长按菜单底（浅色 tone94 / 深色 tone12）。 */
    fun container(context: Context): Int =
        if (night(context)) {
            pick(context, R.color.m3_surface_container, android.R.color.system_neutral1_100, 0f, 0.25f)
        } else {
            pick(context, R.color.m3_surface_container, android.R.color.system_neutral1_900, 0.75f, 1f)
        }

    /**
     * M3 primary：文字按钮与输入框聚焦描边。SDK 34+ 直接用 system_primary_light/dark，
     * 31–33 回落 accent1 tonal（tone40 / tone80）。
     */
    fun primary(context: Context): Int {
        val sdk34 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        return if (night(context)) {
            val res = if (sdk34) android.R.color.system_primary_dark else android.R.color.system_accent1_800
            pick(context, R.color.m3_primary, res, 0.4f, 1f)
        } else {
            val res = if (sdk34) android.R.color.system_primary_light else android.R.color.system_accent1_400
            pick(context, R.color.m3_primary, res, 0f, 0.4f)
        }
    }

    /** 弹窗卡片：20dp 圆角 + 外层 4dp 内缩画窗口阴影。 */
    fun card(context: Context): Drawable {
        val radius = 20 * context.resources.displayMetrics.density
        val color = containerHigh(context)
        val shape = {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(color)
                cornerRadius = radius
            }
        }
        return LayerDrawable(arrayOf(shape(), shape())).apply {
            val inset = (4 * context.resources.displayMetrics.density).toInt()
            setLayerInset(1, inset, inset, inset, inset)
        }
    }

    /** M3 outlined 输入框：16dp 圆角，常态 1dp outline 描边、聚焦 2dp primary。 */
    fun textField(context: Context): Drawable {
        val density = context.resources.displayMetrics.density
        val frame = { width: Int, color: Int ->
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.TRANSPARENT)
                setStroke((width * density).toInt(), color)
                cornerRadius = 16 * density
            }
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), frame(2, primary(context)))
            addState(intArrayOf(), frame(1, ContextCompat.getColor(context, R.color.m3_outline)))
        }
    }
}

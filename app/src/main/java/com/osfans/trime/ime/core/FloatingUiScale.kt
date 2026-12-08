/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

/**
 * 悬浮卡统一的缩放系数：1.0 表示停靠状态不缩放。
 *
 * 输入栏里的候选文字、注音、行高、内边距没有走 View 缩放，只按固定 sp/dp 建过一次，
 * 所以这里放一个可读的全局系数，各视图在 bind/apply 时乘上去。
 */
object FloatingUiScale {
    private var current = 1f

    val factor: Float get() = current

    fun update(scale: Float) {
        current = scale.coerceAtLeast(0.1f)
    }
}

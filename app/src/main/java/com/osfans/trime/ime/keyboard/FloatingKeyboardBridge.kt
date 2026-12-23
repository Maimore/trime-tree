/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.graphics.Rect

/**
 * 悬浮键盘当前的窗口几何，供独立编辑页（ClipEditActivity）避让。
 *
 * 应用窗口永远排在输入法窗口之下，编辑卡片不可能盖住键盘，只能让卡片躲开
 * 键盘占用的区域；坐标取自 IME 窗口，与全屏的编辑页窗口一致。
 */
object FloatingKeyboardBridge {
    private val lock = Any()
    private val cardBounds = Rect()
    private var available = false

    /** 悬浮键盘位置/尺寸变化时回调，编辑页据此重新摆放卡片。 */
    @Volatile
    var onChanged: (() -> Unit)? = null

    fun publish(
        bounds: Rect?,
        active: Boolean,
    ) {
        synchronized(lock) {
            if (active && bounds != null && !bounds.isEmpty) {
                cardBounds.set(bounds)
                available = true
            } else {
                cardBounds.setEmpty()
                available = false
            }
        }
        onChanged?.invoke()
    }

    /** 悬浮键盘可见时写入其矩形并返回 true。 */
    fun copyBounds(out: Rect): Boolean =
        synchronized(lock) {
            if (!available) {
                false
            } else {
                out.set(cardBounds)
                true
            }
        }
}

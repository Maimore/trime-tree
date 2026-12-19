/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.osfans.trime.BuildConfig

/**
 * 桌面长按“源代码”快捷方式入口。
 *
 * 透明 Activity，不打开设置界面，直接拉起浏览器打开关于页使用的 Git 仓库地址。
 */
class ShortcutSourceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.BUILD_GIT_REPO)),
            )
        } catch (_: ActivityNotFoundException) {
            // 设备没有可处理网页的浏览器时不额外弹界面，直接结束。
        } finally {
            finish()
        }
    }
}
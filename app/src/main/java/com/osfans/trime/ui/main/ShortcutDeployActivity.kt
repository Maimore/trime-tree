/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.os.Bundle
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.daemon.launchOnReady

/**
 * 桌面长按“部署”快捷方式入口。
 *
 * 该 Activity 不加载设置界面，只建立一次临时 Rime 连接、触发部署后立刻结束；
 * 部署进度/结果继续走通知栏，失败通知仍可点击查看日志。
 */
class ShortcutDeployActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val connection = RimeDaemon.connect(CONNECTION_NAME)
        connection.launchOnReady { rime ->
            try {
                rime.deploy()
            } finally {
                RimeDaemon.disconnect(CONNECTION_NAME)
            }
        }

        finish()
    }

    private companion object {
        const val CONNECTION_NAME = "shortcut-deploy"
    }
}

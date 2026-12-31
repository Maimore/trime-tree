/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

import com.osfans.trime.data.prefs.AppPrefs
import java.io.File

data class SyncFile(
    val path: String,
    val bytes: ByteArray,
)

/**
 * 只收文本配置与词库：部署产物（build/）、LevelDB 目录（*.userdb）、
 * 语言模型与日志都是运行时生成或体积过大，不进云端。
 */
object RimeSyncFiles {
    private val allowedExt = setOf("yaml", "yml", "txt", "lua", "json", "dict", "conf", "ini", "md")
    private val skipDirNames = setOf("build", ".git", "userdb")

    /** 数据目录里所有可参与同步的路径（跳过部署产物、git 与词典数据库），不限后缀。 */
    fun scan(root: File): List<String> {
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .onEnter {
                it == root || (it.name !in skipDirNames && !it.name.endsWith(".userdb"))
            }.filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .sorted()
            .toList()
    }

    fun collect(root: File): List<SyncFile> {
        if (!root.isDirectory) return emptyList()
        val manual = manualSelection()
        val manualOnly = AppPrefs.defaultInstance().profile.syncManualEnabled.getValue()
        return scan(root)
            .filter { path ->
                if (manualOnly) path in manual else path.substringAfterLast('.', "").lowercase() in allowedExt
            }.mapNotNull { path ->
                runCatching { SyncFile(path, File(root, path).readBytes()) }.getOrNull()
            }
    }

    /** 远端路径是否归同步管理，用来决定哪些远端文件可以随本地删除一并删掉。 */
    fun isManaged(path: String): Boolean {
        val name = path.substringAfterLast('/')
        if (name.isEmpty()) return false
        if (AppPrefs.defaultInstance().profile.syncManualEnabled.getValue()) {
            return path in manualSelection()
        }
        return name.substringAfterLast('.', "").lowercase() in allowedExt
    }

    private fun manualSelection(): Set<String> =
        AppPrefs.defaultInstance().profile.syncManualPaths.getValue()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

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

    fun collect(root: File): List<SyncFile> {
        if (!root.isDirectory) return emptyList()
        val out = ArrayList<SyncFile>()
        root.walkTopDown()
            .onEnter {
                it == root || (it.name !in skipDirNames && !it.name.endsWith(".userdb"))
            }.filter { it.isFile && it.extension.lowercase() in allowedExt }
            .forEach { f ->
                val bytes = runCatching { f.readBytes() }.getOrNull() ?: return@forEach
                out += SyncFile(f.relativeTo(root).invariantSeparatorsPath, bytes)
            }
        return out.sortedBy { it.path }
    }

    /** 远端路径是否归同步管理，用来决定哪些远端文件可以随本地删除一并删掉。 */
    fun isManaged(path: String): Boolean {
        val name = path.substringAfterLast('/')
        if (name.isEmpty()) return false
        return name.substringAfterLast('.', "").lowercase() in allowedExt
    }
}

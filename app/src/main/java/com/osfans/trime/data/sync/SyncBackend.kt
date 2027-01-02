/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

/** 云端后端：上传把本地文件整体推上去，下载以远端为准覆盖本地同名受管文件。 */
interface SyncBackend {
    suspend fun test(): String

    /** 返回提交标识（GitHub 的 commit sha，或 WebDAV 的路径），用于展示。 */
    suspend fun upload(
        files: List<SyncFile>,
        allowDeletion: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): String

    suspend fun download(): List<SyncFile>
}

class SyncException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 上传会让远端丢掉本地已不存在的文件，需要用户确认后才执行。 */
class SyncDeletionRequired(
    val paths: List<String>,
) : Exception("本次会删除远端 ${paths.size} 个文件，需要确认")

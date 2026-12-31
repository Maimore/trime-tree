/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

import androidx.annotation.StringRes
import com.osfans.trime.R
import com.osfans.trime.core.data.DataManager
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateEnum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class SyncBackendType(
    @StringRes override val stringRes: Int,
) : PreferenceDelegateEnum {
    OFF(R.string.sync_backend_off),
    GITHUB(R.string.sync_backend_github),
    WEBDAV(R.string.sync_backend_webdav),
}

/**
 * 云端同步入口：上传把本地受管文件整体推上去，拉取以远端为准覆盖本地后重新部署。
 * 只处理配置与词库，不碰 build/ 与 *.userdb。
 */
object SyncManager {
    private val prefs get() = AppPrefs.defaultInstance().profile

    fun backend(): SyncBackend? =
        when (prefs.syncBackend.getValue()) {
            SyncBackendType.OFF -> null

            SyncBackendType.GITHUB -> {
                val owner = prefs.githubOwner.getValue().trim()
                val repo = prefs.githubRepo.getValue().trim()
                if (owner.isEmpty() || repo.isEmpty()) return null
                GitHubSyncBackend(
                    owner = owner,
                    repo = repo,
                    branch = prefs.githubBranch.getValue().trim().ifBlank { "main" },
                    token = prefs.githubToken.getValue().trim(),
                )
            }

            SyncBackendType.WEBDAV -> {
                val url = prefs.webdavUrl.getValue().trim()
                if (url.isEmpty()) return null
                WebDavSyncBackend(
                    baseUrl = url,
                    userName = prefs.webdavUser.getValue(),
                    password = prefs.webdavPassword.getValue(),
                )
            }
        }

    fun isConfigured(): Boolean = backend() != null

    suspend fun uploadNow(): Int =
        withContext(Dispatchers.IO) {
            val target = backend() ?: throw SyncException("云端同步还没配置好")
            val files = RimeSyncFiles.collect(DataManager.userDataDir)
            target.upload(files)
            markSynced(true)
            files.size
        }

    suspend fun downloadNow(): Int =
        withContext(Dispatchers.IO) {
            val source = backend() ?: throw SyncException("云端同步还没配置好")
            val files = source.download()
            val root = DataManager.userDataDir
            if (!root.isDirectory && !root.mkdirs()) {
                throw SyncException("数据目录不可写：${root.absolutePath}")
            }
            files.forEach { file ->
                val target = File(root, file.path)
                target.parentFile?.mkdirs()
                target.writeBytes(file.bytes)
            }
            markSynced(true)
            RimeDaemon.restartRime(fullCheck = true)
            files.size
        }

    suspend fun test(): String =
        withContext(Dispatchers.IO) {
            (backend() ?: throw SyncException("云端同步还没配置好")).test()
        }

    fun markSynced(success: Boolean) {
        prefs.lastBackgroundSyncStatus.setValue(success)
        prefs.lastBackgroundSyncTime.setValue(System.currentTimeMillis())
    }
}

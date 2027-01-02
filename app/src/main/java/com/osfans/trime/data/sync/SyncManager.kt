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
import com.osfans.trime.data.prefs.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class SyncBackendType(
    @StringRes override val stringRes: Int,
    @StringRes val shortStringRes: Int,
) : PreferenceDelegateEnum {
    OFF(R.string.sync_backend_off, R.string.sync_backend_off),
    GITHUB(R.string.sync_backend_github, R.string.sync_backend_github_short),
    WEBDAV(R.string.sync_backend_webdav, R.string.sync_backend_webdav),
}

/**
 * 云端同步入口：上传把本地受管文件整体推上去，拉取以远端为准覆盖本地后重新部署。
 * 只处理配置与词库，不碰 build/ 与 *.userdb。
 */
object SyncManager {
    private val prefs get() = AppPrefs.defaultInstance().profile

    fun backend(): SyncBackend? {
        val type = prefs.syncBackend.getValue()
        if (type == SyncBackendType.OFF) return null
        return backendOf(
            type,
            SyncCredentials(
                githubOwner = prefs.githubOwner.getValue().trim(),
                githubRepo = prefs.githubRepo.getValue().trim(),
                githubBranch = prefs.githubBranch.getValue().trim().ifBlank { "main" },
                githubToken = SecretStore.decrypt(prefs.githubToken.getValue()).trim(),
                webdavUrl = prefs.webdavUrl.getValue().trim(),
                webdavUser = SecretStore.decrypt(prefs.webdavUser.getValue()),
                webdavPassword = SecretStore.decrypt(prefs.webdavPassword.getValue()),
            ),
        )
    }

    /** 用给定参数构造后端，供设置页在保存前试连接。 */
    fun backendOf(
        type: SyncBackendType,
        creds: SyncCredentials,
    ): SyncBackend? =
        when (type) {
            SyncBackendType.OFF -> null

            SyncBackendType.GITHUB -> {
                if (creds.githubOwner.isBlank() || creds.githubRepo.isBlank()) return null
                GitHubSyncBackend(
                    owner = creds.githubOwner,
                    repo = creds.githubRepo,
                    branch = creds.githubBranch.ifBlank { "main" },
                    token = creds.githubToken,
                )
            }

            SyncBackendType.WEBDAV -> {
                if (creds.webdavUrl.isBlank()) return null
                WebDavSyncBackend(
                    baseUrl = creds.webdavUrl,
                    userName = creds.webdavUser,
                    password = creds.webdavPassword,
                )
            }
        }

    fun isConfigured(): Boolean = backend() != null

    suspend fun uploadNow(
        allowDeletion: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Int =
        withContext(Dispatchers.IO) {
            val target = backend() ?: throw SyncException("云端同步还没配置好")
            val files = RimeSyncFiles.collect(DataManager.userDataDir)
            // 空目录（首次安装、目录被清、direct boot）会让后端把远端受管文件当成已删除
            if (files.isEmpty()) throw SyncException("本地没有可同步的文件，已中止上传，避免清空云端")
            target.upload(files, allowDeletion, onProgress)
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
            RimeDaemon.restartRime(fullCheck = true)
            files.size
        }

    suspend fun test(): String =
        withContext(Dispatchers.IO) {
            (backend() ?: throw SyncException("云端同步还没配置好")).test()
        }

    /** 手动上传成功：只刷新「上次上传」。 */
    fun markUploaded(success: Boolean) {
        prefs.lastUploadStatus.setValue(success)
        prefs.lastUploadTime.setValue(System.currentTimeMillis())
    }

    /** 从云端恢复成功：只刷新「上次恢复」。 */
    fun markRestored(success: Boolean) {
        prefs.lastRestoreStatus.setValue(success)
        prefs.lastRestoreTime.setValue(System.currentTimeMillis())
    }

    /** 后台定时同步：只刷新「上次定时」。 */
    fun markBackgroundSynced(success: Boolean) {
        prefs.lastBackgroundSyncStatus.setValue(success)
        prefs.lastBackgroundSyncTime.setValue(System.currentTimeMillis())
    }
}

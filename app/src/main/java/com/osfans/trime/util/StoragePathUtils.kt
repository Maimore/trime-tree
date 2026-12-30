// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.util

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File

object StoragePathUtils {
    /**
     * 把 SAF 选中的目录 Uri 还原成真实路径。仅在持有「所有文件访问权限」时可用，
     * 无法还原（云盘、非本地卷）返回 null。
     */
    fun treeUriToFile(uri: Uri): File? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        if (docId.startsWith("raw:")) return File(docId.removePrefix("raw:"))
        val volume = docId.substringBefore(':', "")
        val relative = docId.substringAfter(':', "")
        val root =
            when {
                volume.isEmpty() || volume.equals("primary", true) ->
                    @Suppress("DEPRECATION")
                    Environment.getExternalStorageDirectory()

                else -> File("/storage", volume)
            }
        if (!root.isDirectory) return null
        return if (relative.isEmpty()) root else File(root, relative)
    }

    fun isWritableDir(dir: File): Boolean = (dir.isDirectory || dir.mkdirs()) && dir.canWrite()
}

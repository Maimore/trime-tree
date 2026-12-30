// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.util

import java.io.File
import java.io.IOException

object FileUtils {
    fun rename(
        src: File,
        newName: String,
    ): Result<File> {
        if (!src.exists()) {
            return Result.failure(NoSuchFileException(src))
        }
        if (newName.isBlank()) {
            return Result.failure(IllegalArgumentException("New name is blank"))
        }
        if (newName == src.name) return Result.success(src)
        val newFile = src.resolveSibling(newName)
        return if (!newFile.exists() && src.renameTo(newFile)) {
            Result.success(newFile)
        } else {
            Result.failure(IllegalStateException("Rename file '${src.name}' to $newName failed"))
        }
    }

    /** 递归复制 [src] 到 [dst]，同名文件覆盖；目标在源内部时直接拒绝，避免自复制。 */
    fun copyTree(
        src: File,
        dst: File,
    ) {
        val srcPath = src.canonicalPath
        val dstPath = dst.canonicalPath
        if (dstPath == srcPath || dstPath.startsWith(srcPath + File.separator)) return
        dst.mkdirs()
        src.listFiles()?.forEach { child ->
            val target = File(dst, child.name)
            if (child.isDirectory) copyTree(child, target) else child.copyTo(target, overwrite = true)
        }
    }

    fun delete(file: File): Result<Unit> = runCatching {
        if (!file.exists()) return Result.success(Unit)
        val res =
            if (file.isDirectory) {
                file
                    .walkBottomUp()
                    .fold(true) { acc, file ->
                        if (file.exists()) file.delete() else acc
                    }
            } else {
                file.delete()
            }
        if (!res) {
            throw IOException("Cannot delete ${file.path}")
        }
    }
}

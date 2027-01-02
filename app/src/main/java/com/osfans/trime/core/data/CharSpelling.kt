/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/** 单字的五笔拆分与带调拼音，取自用户自己装的 wubi86_char_spelling 字典（opencc 的「字\t值」格式）。 */
object CharSpelling {
    private const val FILE_NAME = "wubi86_char_spelling.txt"

    /** 旧名，改名前的文件继续可用。 */
    private const val LEGACY_FILE_NAME = "86wubi_spelling.txt"

    class Entry(
        val roots: String,
        val code: String,
        val readings: List<String>,
    )

    @Volatile
    private var table: Map<String, Entry>? = null

    /** 只认单字；词组一律返回 null。 */
    suspend fun find(text: String): Entry? {
        if (text.length != 1) return null
        val loaded = table ?: withContext(Dispatchers.IO) { load() }.also { table = it }
        return loaded[text]
    }

    private fun candidates(): List<File> {
        val userDir = UserDataManager.userDataDir
        val sharedDir = DataManager.sharedDataDir
        return listOf(FILE_NAME, LEGACY_FILE_NAME).flatMap { name ->
            listOf(
                File(userDir, name),
                File(userDir, "opencc/$name"),
                File(sharedDir, name),
                File(sharedDir, "opencc/$name"),
            )
        }
    }

    private fun load(): Map<String, Entry> {
        val file = candidates().firstOrNull { it.isFile } ?: run {
            Timber.w("$FILE_NAME (or $LEGACY_FILE_NAME) not found, long-press info disabled")
            return emptyMap()
        }
        return runCatching {
            val map = HashMap<String, Entry>(8192)
            file.forEachLine { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachLine
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEachLine
                val key = line.substring(0, tab).trim()
                if (key.length != 1) return@forEachLine
                val parts = line.substring(tab + 1).trim()
                    .removeSurrounding("[", "]")
                    .split(",")
                val roots = parts.getOrNull(0).orEmpty().trim()
                val code = parts.getOrNull(1).orEmpty().trim()
                val readings = parts.getOrNull(2).orEmpty()
                    .split("_")
                    .map { it.replace(" ", "").trim() }
                    .filter { it.isNotEmpty() }
                if (roots.isEmpty() && code.isEmpty() && readings.isEmpty()) return@forEachLine
                map[key] = Entry(roots, code, readings)
            }
            map
        }.getOrElse {
            Timber.w(it, "failed to load $FILE_NAME")
            emptyMap()
        }
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core.data

import timber.log.Timber
import java.io.File

/**
 * 部署前把屏蔽清单落到主词库：清单命中的词从 `*.dict.yaml` 里删除，
 * 重编译后即彻底消失。幂等，已清过的词再跑命中为零。
 */
object DictPruner {
    private const val BLACKLIST = "blacklist.txt"

    /** 返回本次删除的条目总数；没有清单、没有可写词库或全部已清时返回 0。 */
    fun apply(dir: File): Int {
        val list = File(dir, BLACKLIST)
        if (!list.isFile) return 0
        val words = list.readLines()
            .map { it.substringAfterLast('\t').substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .toHashSet()
        if (words.isEmpty()) return 0

        val dicts = dir.listFiles { f ->
            f.isFile && f.name.endsWith(".dict.yaml") && !f.name.startsWith("user.")
        } ?: return 0

        var total = 0
        dicts.forEach { dict ->
            val removed = runCatching { prune(dict, words) }.getOrElse {
                Timber.w(it, "dict prune failed: %s", dict.name)
                0
            }
            if (removed > 0) {
                total += removed
                Timber.i("dict prune: %s -%d", dict.name, removed)
            }
        }
        return total
    }

    /** 只动 `...` 之后的数据行，按首列（词）精确匹配；改动前留一份 `.bak`。 */
    private fun prune(dict: File, words: Set<String>): Int {
        val tmp = File(dict.parentFile, "${dict.name}.pruning")
        var removed = 0
        var inBody = false
        tmp.outputStream().bufferedWriter().use { out ->
            dict.inputStream().bufferedReader().use { input ->
                while (true) {
                    val line = input.readLine() ?: break
                    if (!inBody) {
                        out.write(line)
                        out.write("\n")
                        if (line.trim() == "...") inBody = true
                        continue
                    }
                    val tab = line.indexOf('\t')
                    if (tab > 0 && !line.startsWith("#") && line.substring(0, tab) in words) {
                        removed++
                        continue
                    }
                    out.write(line)
                    out.write("\n")
                }
            }
        }
        if (removed == 0) {
            tmp.delete()
            return 0
        }
        val bak = File(dict.parentFile, "${dict.name}.bak")
        if (!bak.exists()) dict.copyTo(bak, overwrite = false)
        if (!tmp.renameTo(dict)) {
            tmp.copyTo(dict, overwrite = true)
            tmp.delete()
        }
        return removed
    }
}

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
        if (!list.isFile) {
            Timber.i("dict prune: 无清单 %s", list.path)
            return 0
        }
        val words = list.readLines()
            .map { it.substringAfterLast('\t').substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .toHashSet()
        Timber.i("dict prune: 清单 %d 词", words.size)
        if (words.isEmpty()) return 0

        val dicts = dir.listFiles { f ->
            f.isFile && f.name.endsWith(".dict.yaml") && !f.name.startsWith("user.")
        }.orEmpty()
        Timber.i(
            "dict prune: 词库 %d 份 %s",
            dicts.size,
            dicts.take(6).joinToString { it.name },
        )

        var removed = 0
        val hit = HashSet<String>()
        dicts.forEach { dict ->
            val got = runCatching { prune(dict, words) }.getOrElse {
                Timber.w(it, "dict prune 失败: %s", dict.name)
                emptySet()
            }
            if (got.isEmpty()) {
                Timber.i("dict prune: %s 未命中", dict.name)
            } else {
                hit.addAll(got)
                removed += got.size
                Timber.i("dict prune: %s -%d %s", dict.name, got.size, got.take(8).joinToString())
            }
        }
        val miss = words - hit
        if (miss.isNotEmpty()) {
            Timber.i("dict prune: 未命中 %d 个 %s", miss.size, miss.take(10).joinToString())
        }
        return removed
    }

    /** 只动 `...` 之后的数据行，按首列（词）精确匹配；改动前留一份 `.bak`。 */
    private fun prune(dict: File, words: Set<String>): Set<String> {
        val tmp = File(dict.parentFile, "${dict.name}.pruning")
        val hit = HashSet<String>()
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
                    if (tab > 0 && !line.startsWith("#")) {
                        val word = line.substring(0, tab)
                        if (word in words) {
                            hit.add(word)
                            continue
                        }
                    }
                    out.write(line)
                    out.write("\n")
                }
            }
        }
        if (hit.isEmpty()) {
            tmp.delete()
            return emptySet()
        }
        val bak = File(dict.parentFile, "${dict.name}.bak")
        if (!bak.exists()) dict.copyTo(bak, overwrite = false)
        if (!tmp.renameTo(dict)) {
            tmp.copyTo(dict, overwrite = true)
            tmp.delete()
        }
        return hit
    }
}

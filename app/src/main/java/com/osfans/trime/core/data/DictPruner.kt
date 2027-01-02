/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core.data

import timber.log.Timber
import java.io.File

/**
 * 部署前把屏蔽清单落到主词库：`[global]` 段清所有词库，`[方案 id]` 段只清该方案
 * 引用的那份词库（按 schema 的 translator/dictionary 解析）。幂等，已清过的词再跑命中为零。
 */
object DictPruner {
    /** 返回本次删除的条目总数；没有清单、没有可写词库或全部已清时返回 0。 */
    fun apply(dir: File): Int {
        val sections = BlacklistFile.read(BlacklistFile.file(dir))
        if (sections.isEmpty()) {
            Timber.i("dict prune: 清单为空")
            return 0
        }
        val global = sections[BlacklistFile.GLOBAL].orEmpty()
        val perSchema = sections.filterKeys { it != BlacklistFile.GLOBAL }
        Timber.i(
            "dict prune: global %d 词 %s",
            global.size,
            perSchema.entries.joinToString { "${it.key}:${it.value.size}" },
        )

        val dicts = dir.listFiles { f ->
            f.isFile && f.name.endsWith(".dict.yaml") && !f.name.startsWith("user.")
        }.orEmpty()
        if (dicts.isEmpty()) {
            Timber.i("dict prune: 无词库")
            return 0
        }
        val schemaDicts = schemaDictFiles(dir)
        Timber.i("dict prune: 方案->词库 %s", schemaDicts.entries.joinToString { "${it.key}->${it.value}" })

        val targets = LinkedHashMap<File, MutableSet<String>>()
        val dictSchemas = HashMap<File, MutableList<String>>()
        dicts.forEach { dict -> targets.getOrPut(dict) { HashSet() }.addAll(global) }
        perSchema.forEach { (schema, words) ->
            val name = schemaDicts[schema] ?: "$schema.dict.yaml"
            val target = dicts.firstOrNull { it.name == name }
            if (target == null) {
                Timber.i("dict prune: 方案 %s 的词库 %s 不存在，%d 词跳过", schema, name, words.size)
            } else {
                dictSchemas.getOrPut(target) { ArrayList() }.add(schema)
                targets.getValue(target).addAll(words)
            }
        }

        var removed = 0
        val drop = LinkedHashMap<String, MutableSet<String>>()
        targets.forEach { (dict, words) ->
            if (words.isEmpty()) return@forEach
            val got = runCatching { prune(dict, words) }.getOrElse {
                Timber.w(it, "dict prune 失败: %s", dict.name)
                emptySet()
            }
            if (got.isEmpty()) {
                Timber.i("dict prune: %s 未命中 %d 词", dict.name, words.size)
                return@forEach
            }
            removed += got.size
            Timber.i("dict prune: %s -%d %s", dict.name, got.size, got.take(8).joinToString())
            // 只在真删到的情况下把词从清单里摘掉；词库里没有的词留着继续屏蔽
            got.forEach { word ->
                if (word in global) drop.getOrPut(BlacklistFile.GLOBAL) { HashSet() }.add(word)
                dictSchemas[dict].orEmpty().forEach { schema ->
                    if (sections[schema]?.contains(word) == true) {
                        drop.getOrPut(schema) { HashSet() }.add(word)
                    }
                }
            }
        }
        if (drop.isNotEmpty()) {
            val count = drop.values.sumOf { it.size }
            runCatching { BlacklistFile.remove(BlacklistFile.file(dir), drop) }
                .onFailure { Timber.w(it, "dict prune: 清单清理失败") }
            Timber.i("dict prune: 清单摘掉 %d 词 %s", count, drop.entries.joinToString { "${it.key}:${it.value.size}" })
        }
        return removed
    }

    /** 从 `*.schema.yaml` 读 schema_id 与 translator/dictionary，拼成词库文件名。 */
    private fun schemaDictFiles(dir: File): Map<String, String> {
        val out = HashMap<String, String>()
        dir.listFiles { f -> f.isFile && f.name.endsWith(".schema.yaml") }?.forEach { schema ->
            var top = ""
            var id: String? = null
            var dict: String? = null
            schema.forEachLine { raw ->
                val line = raw.substringBefore('#').trimEnd()
                val text = line.trim()
                if (text.isEmpty()) return@forEachLine
                if (line[0] != ' ' && line[0] != '\t') {
                    top = text
                    return@forEachLine
                }
                if (top == "schema:" && text.startsWith("schema_id:")) {
                    id = text.substringAfter(':').trim()
                }
                if (top == "translator:" && text.startsWith("dictionary:")) {
                    dict = text.substringAfter(':').trim()
                }
            }
            val schemaId = id ?: return@forEach
            val dictName = dict ?: return@forEach
            out[schemaId] = if (dictName.endsWith(".dict.yaml")) dictName else "$dictName.dict.yaml"
        }
        return out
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

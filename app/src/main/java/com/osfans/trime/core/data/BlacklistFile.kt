/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.core.data

import java.io.File

/**
 * 屏蔽清单：`[方案 id]` 分段，`[global]` 段或无段头的行对所有词库生效。
 * 分段头不是任何候选文本，lua 侧按行取词不会误伤。
 */
object BlacklistFile {
    const val NAME = "blacklist.txt"
    const val GLOBAL = "global"

    fun file(dir: File) = File(dir, NAME)

    fun read(file: File): Map<String, Set<String>> {
        val out = LinkedHashMap<String, MutableSet<String>>()
        if (!file.isFile) return out
        var section = GLOBAL
        file.forEachLine { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("[") && line.endsWith("]") -> {
                    section = line.substring(1, line.length - 1).trim().ifEmpty { GLOBAL }
                }
                else -> {
                    val word = line.substringAfterLast('\t').substringBefore('#').trim()
                    if (word.isNotEmpty()) out.getOrPut(section) { LinkedHashSet() }.add(word)
                }
            }
        }
        return out
    }

    /** 目标段或 global 段里已有都算已屏蔽。 */
    fun contains(sections: Map<String, Set<String>>, section: String, word: String): Boolean =
        sections[section]?.contains(word) == true || sections[GLOBAL]?.contains(word) == true

    /** 追加到目标段末尾；文件还没有任何段头时，先把已有行收进 `[global]`。 */
    fun append(file: File, section: String, word: String) {
        val lines = if (file.isFile) file.readLines().toMutableList() else mutableListOf()
        if (lines.isNotEmpty() && lines.none { it.trim().startsWith("[") && it.trim().endsWith("]") }) {
            lines.add(0, "[$GLOBAL]")
        }
        val header = "[$section]"
        val at = lines.indexOfFirst { it.trim().equals(header, ignoreCase = true) }
        if (at < 0) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add(header)
            lines.add(word)
        } else {
            var end = at + 1
            while (end < lines.size && !lines[end].trim().startsWith("[")) end++
            var insertAt = end
            while (insertAt > at + 1 && lines[insertAt - 1].isBlank()) insertAt--
            lines.add(insertAt, word)
        }
        file.writeText(lines.joinToString("\n").trimEnd() + "\n")
    }

    /** 移除已在词库清掉的词；段内被清空则连段头一起删。内容没变就不写文件。 */
    fun remove(file: File, drop: Map<String, Set<String>>) {
        if (drop.isEmpty() || !file.isFile) return
        val out = ArrayList<String>()
        var section = GLOBAL
        var header: String? = null
        val body = ArrayList<String>()

        fun flush() {
            val kept = body.filter { line ->
                val word = line.substringAfterLast('\t').substringBefore('#').trim()
                word.isEmpty() || drop[section]?.contains(word) != true
            }
            if (kept.isNotEmpty()) {
                header?.let(out::add)
                out.addAll(kept)
            }
            body.clear()
            header = null
        }

        file.forEachLine { raw ->
            val line = raw.trim()
            when {
                line.startsWith("[") && line.endsWith("]") -> {
                    flush()
                    section = line.substring(1, line.length - 1).trim().ifEmpty { GLOBAL }
                    header = raw
                }
                line.isEmpty() -> Unit
                else -> body.add(raw)
            }
        }
        flush()

        val text = buildString {
            out.forEachIndexed { i, line ->
                if (i > 0 && line.trim().startsWith("[")) append('\n')
                append(line).append('\n')
            }
        }
        if (text != file.readText()) file.writeText(text)
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.userdict

import com.osfans.trime.core.data.UserDataManager
import timber.log.Timber
import java.io.File

/** 造词写入 user.dict.yaml；只是文本，引擎要部署后才检索得到。 */
object UserPhraseStore {
    const val MAX_WORD_LENGTH = 10
    private const val FILE_NAME = "user.dict.yaml"
    private const val DEFAULT_WEIGHT = 100000000L
    private val CODE_REGEX = Regex("^[a-z]+$")

    private val HEADER =
        """
        # Rime dictionary: user
        # encoding: utf-8
        ---
        name: user
        version: "1.0"
        sort: by_weight
        columns:
          - text
          - code
          - weight
        ...
        """.trimIndent() + "\n"

    sealed interface Result {
        data class Saved(val word: String) : Result

        data class Duplicated(val word: String) : Result

        data class Rejected(val reason: Reason) : Result

        data object Failed : Result
    }

    enum class Reason { EMPTY_WORD, TOO_LONG, BAD_CODE }

    fun save(word: String, code: String): Result {
        val w = word.trim()
        val c = code.trim().lowercase()
        if (w.isEmpty()) return Result.Rejected(Reason.EMPTY_WORD)
        if (w.codePointCount(0, w.length) > MAX_WORD_LENGTH) return Result.Rejected(Reason.TOO_LONG)
        if (!CODE_REGEX.matches(c)) return Result.Rejected(Reason.BAD_CODE)
        return try {
            val file = File(UserDataManager.userDataDir, FILE_NAME)
            val text = if (file.exists()) file.readText() else ""
            if (text.isBlank()) {
                file.writeText(HEADER + entryOf(w, c))
                return Result.Saved(w)
            }
            if (containsWord(text, w)) return Result.Duplicated(w)
            val lead = if (text.endsWith("\n")) "" else "\n"
            file.appendText(lead + entryOf(w, c))
            Result.Saved(w)
        } catch (e: Exception) {
            Timber.w(e, "造词写入失败")
            Result.Failed
        }
    }

    private fun entryOf(word: String, code: String) = "$word\t$code\t$DEFAULT_WEIGHT\n"

    /** 只按字词判重，同词不同码也算已存在。 */
    private fun containsWord(text: String, word: String): Boolean {
        val lines = text.lineSequence().map { it.trimEnd() }.filter { it.isNotEmpty() }.toList()
        val fence = lines.indexOfFirst { it == "..." }
        val body = if (fence >= 0) lines.drop(fence + 1) else lines.filter { it.contains('\t') }
        return body.any { !it.startsWith("#") && it.substringBefore('\t') == word }
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.clip

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * 草稿的读写入口，形状跟 [FavoriteHelper] 一致：新的排前面，重复文本只刷新时间。
 */
object DraftHelper : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.Default) {
    private val database: ClipDatabase get() = ClipDatabaseHolder.get()
    private val dao: DraftDao get() = database.draftDao()

    private val mutex = Mutex()

    fun init(context: Context) {
        ClipDatabaseHolder.init(context)
    }

    fun allEntities() = dao.all()

    suspend fun delete(id: Int) = dao.delete(id)

    suspend fun deleteAll() = dao.deleteAll()

    suspend fun updateText(
        id: Int,
        text: String,
    ) = dao.updateText(id, text)

    fun addNewEntity(
        text: String,
        maxSize: Int = 10,
    ) {
        launch {
            mutex.withLock {
                if (text.isBlank() || maxSize <= 0) return@withLock
                val timestamp = System.currentTimeMillis()
                try {
                    dao.find(text)?.let {
                        dao.updateTimestamp(it.id, timestamp)
                        dao.trimTo(maxSize)
                        return@withLock
                    }
                    dao.insert(DraftEntity(text = text, timestamp = timestamp))
                    if (limit > 0) dao.trim(limit)
                    dao.trimTo(maxSize)
                } catch (e: Exception) {
                    Timber.w("Failed to update draft database: $e")
                }
            }
        }
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.clip

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface DraftDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DraftEntity): Long

    @Query("UPDATE ${DraftEntity.TABLE_NAME} SET text=:text WHERE id=:id")
    suspend fun updateText(
        id: Int,
        text: String,
    )

    @Query("UPDATE ${DraftEntity.TABLE_NAME} SET timestamp=:timestamp WHERE id=:id")
    suspend fun updateTimestamp(
        id: Int,
        timestamp: Long,
    )

    @Query("DELETE FROM ${DraftEntity.TABLE_NAME} WHERE id=:id")
    suspend fun delete(id: Int)

    @Query("DELETE FROM ${DraftEntity.TABLE_NAME}")
    suspend fun deleteAll()

    @Query(
        "DELETE FROM ${DraftEntity.TABLE_NAME} WHERE id NOT IN " +
            "(SELECT id FROM ${DraftEntity.TABLE_NAME} ORDER BY timestamp DESC LIMIT :maxSize)",
    )
    suspend fun trimTo(maxSize: Int)

    @Query("DELETE FROM ${DraftEntity.TABLE_NAME} WHERE id NOT IN (SELECT id FROM ${DraftEntity.TABLE_NAME} ORDER BY timestamp DESC LIMIT :limit)")
    suspend fun trim(limit: Int)

    @Query("SELECT * FROM ${DraftEntity.TABLE_NAME} ORDER BY timestamp DESC")
    fun all(): PagingSource<Int, DraftEntity>

    @Query("SELECT * FROM ${DraftEntity.TABLE_NAME} WHERE text=:text LIMIT 1")
    suspend fun find(text: String): DraftEntity?
}

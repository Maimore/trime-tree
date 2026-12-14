/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.clip

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 草稿：老版本 `draft.db` 里那张表的重写版，跟收藏共用 [ClipDatabase]。
 */
@Entity(tableName = DraftEntity.TABLE_NAME)
data class DraftEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val text: String,
    @ColumnInfo(defaultValue = "-1")
    val timestamp: Long = System.currentTimeMillis(),
) {
    companion object {
        const val TABLE_NAME = "draft"
    }
}

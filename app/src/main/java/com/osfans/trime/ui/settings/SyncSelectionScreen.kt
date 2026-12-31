/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.core.data.DataManager
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.ui.preference.rememberPreferenceState
import com.osfans.trime.data.sync.RimeSyncFiles
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SwitchPreference

/**
 * 逐文件挑选要同步的内容。开关关闭时按默认规则（配置与词库）自动收集，
 * 打开后只同步勾选的路径，未勾选的一个都不传。
 */
@Composable
fun SyncSelectionScreen(modifier: Modifier = Modifier) {
    val prefs = remember { AppPrefs.defaultInstance().profile }
    val root = remember { DataManager.userDataDir }
    val files = remember(root) { RimeSyncFiles.scan(root) }
    val manualEnabled by rememberPreferenceState(prefs.syncManualEnabled)
    val manualRaw by rememberPreferenceState(prefs.syncManualPaths)
    val selected =
        remember(manualRaw, files) {
            manualRaw.lines().map { it.trim() }.filter { it.isNotEmpty() && it in files }.toSet()
        }
    val groups =
        remember(files) {
            files.groupBy { path ->
                val dir = path.substringBeforeLast('/', "")
                dir.ifEmpty { "." }
            }.toSortedMap()
        }

    fun writeSelection(next: Set<String>) {
        prefs.syncManualPaths.setValue(next.sorted().joinToString("\n"))
    }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item {
                PreferenceSection(title = stringResource(R.string.sync_selection)) {
                    SwitchPreference(
                        title = stringResource(R.string.sync_manual_only),
                        summary = stringResource(R.string.sync_manual_only_hint),
                        checked = manualEnabled,
                        onCheckedChange = { checked ->
                            if (checked && selected.isEmpty()) writeSelection(files.toSet())
                            prefs.syncManualEnabled.setValue(checked)
                        },
                    )
                }
            }
            if (manualEnabled) {
                item {
                    PreferenceSection(title = stringResource(R.string.sync_selection_actions)) {
                        Preference(
                            title = stringResource(R.string.sync_select_all),
                            summary = stringResource(R.string.sync_selected_count, selected.size, files.size),
                            showChevron = false,
                            onClick = { writeSelection(files.toSet()) },
                        )
                        PreferenceDivider()
                        Preference(
                            title = stringResource(R.string.sync_select_none),
                            showChevron = false,
                            onClick = { writeSelection(emptySet()) },
                        )
                    }
                }
                groups.forEach { (dir, paths) ->
                    item(key = "dir:$dir") {
                        PreferenceSection(
                            title = if (dir == ".") stringResource(R.string.sync_selection_root) else dir,
                        ) {
                            Column {
                                paths.forEach { path ->
                                    val name = path.substringAfterLast('/')
                                    SyncFileRow(
                                        title = name,
                                        checked = path in selected,
                                        onCheckedChange = { checked ->
                                            val next = selected.toMutableSet()
                                            if (checked) next.add(path) else next.remove(path)
                                            writeSelection(next)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Text(
                        text = stringResource(R.string.sync_manual_off_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncFileRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(Modifier.width(8.dp))
        Text(text = title, style = MaterialTheme.typography.bodyMedium)
    }
}

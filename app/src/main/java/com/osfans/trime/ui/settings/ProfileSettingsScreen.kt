/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import android.content.res.Resources
import android.os.Parcelable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.core.data.DataManager
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.ui.common.LoadingDialog
import com.osfans.trime.ui.main.MainViewModel
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceAlertDialog
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.ui.preference.SwitchPreference
import com.osfans.trime.ui.preference.rememberPreferenceState
import com.osfans.trime.util.FileUtils
import com.osfans.trime.util.ResourceUtils
import com.osfans.trime.util.StoragePathUtils
import com.osfans.trime.util.buildDocumentsProviderIntent
import com.osfans.trime.util.customFormatTimeInDefault
import com.osfans.trime.util.toast
import io.github.whiredplanck.storageaccess.StorageAccess
import timber.log.Timber
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize

@Parcelize
private sealed interface ProfileDialog : Parcelable {
    @Parcelize
    data object ChangeDataPath : ProfileDialog

    @Parcelize
    data object SyncInterval : ProfileDialog

    @Parcelize
    data class Reset(val files: List<String>) : ProfileDialog
}

@Composable
fun ProfileSettingsScreen(
    viewModel: MainViewModel,
    storageAccess: StorageAccess,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AppPrefs.defaultInstance().profile }
    var dialog by rememberSaveable { mutableStateOf<ProfileDialog?>(null) }
    var loading by rememberSaveable { mutableStateOf<Int?>(null) }
    val backgroundSync by rememberPreferenceState(prefs.periodicBackgroundSync)
    val syncInterval by rememberPreferenceState(prefs.periodicBackgroundSyncInterval)
    val lastSyncTime by rememberPreferenceState(prefs.lastBackgroundSyncTime)
    val lastSyncStatus by rememberPreferenceState(prefs.lastBackgroundSyncStatus)

    val onSyncChange = remember(prefs, viewModel) {
        PreferenceDelegate.OnChangeListener<Any> { _, _ ->
            // MainActivity starts or cancels the work on pause according to the pref.
            viewModel.restartBackgroundSyncWork.value = true
        }
    }
    DisposableEffect(prefs, viewModel, onSyncChange) {
        prefs.periodicBackgroundSync.registerOnChangeListener(onSyncChange)
        prefs.periodicBackgroundSyncInterval.registerOnChangeListener(onSyncChange)
        onDispose {
            prefs.periodicBackgroundSync.unregisterOnChangeListener(onSyncChange)
            prefs.periodicBackgroundSyncInterval.unregisterOnChangeListener(onSyncChange)
        }
    }

    fun pickDataPath() {
        scope.launch {
            val picked = storageAccess.pickDirectory() ?: return@launch
            loading = R.string.loading
            val result =
                runCatching {
                    withContext(Dispatchers.IO) {
                        val target = StoragePathUtils.treeUriToFile(picked.uri)
                            ?: error("unresolved tree uri")
                        check(StoragePathUtils.isWritableDir(target)) { "target not writable" }
                        val old = DataManager.userDataDir
                        if (old.canonicalPath != target.canonicalPath) {
                            check(!target.canonicalPath.startsWith(old.canonicalPath + File.separator)) {
                                "target nested in current data dir"
                            }
                            FileUtils.copyTree(old, target)
                        }
                        target.absolutePath
                    }
                }
            loading = null
            result
                .onSuccess { path ->
                    prefs.userDataPath.setValue(path)
                    context.toast(R.string.user_data_dir_changed)
                    withContext(Dispatchers.IO) { RimeDaemon.restartRime(fullCheck = true) }
                }.onFailure {
                    Timber.w(it, "switch user data dir failed")
                    context.toast(R.string.user_data_dir_change_failed)
                }
        }
    }

    fun syncUserDataNow() {
        scope.launch {
            loading = R.string.loading
            val result = runCatching { viewModel.rime.runOnReady { syncUserData() } }
            loading = null
            result
                .onSuccess { success ->
                    context.toast(
                        if (success) R.string.sync_user_data_success else R.string.sync_user_data_failure,
                    )
                }.onFailure { context.toast(R.string.sync_user_data_failure) }
        }
    }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                PreferenceSection(title = stringResource(R.string.storage)) {
                    Preference(
                        title = stringResource(R.string.user_data_dir),
                        summary = DataManager.userDataDir.absolutePath,
                        icon = R.drawable.ic_sym_folder_open_24,
                        showChevron = false,
                        onClick = { dialog = ProfileDialog.ChangeDataPath },
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.synchronization)) {
                    Preference(
                        title = stringResource(R.string.sync_user_data_immediately),
                        icon = R.drawable.ic_sym_sync_24,
                        showChevron = false,
                        onClick = ::syncUserDataNow,
                    )
                    PreferenceDivider()
                    SwitchPreference(
                        title = stringResource(R.string.periodic_background_sync),
                        summary = backgroundSyncSummary(
                            resources = resources,
                            enabled = backgroundSync,
                            lastSyncTime = lastSyncTime,
                            lastSyncStatus = lastSyncStatus,
                        ),
                        icon = R.drawable.ic_sym_schedule_24,
                        checked = backgroundSync,
                        onCheckedChange = { prefs.periodicBackgroundSync.setValue(it) },
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.periodic_background_sync_interval),
                        summary = syncInterval.toString(),
                        icon = R.drawable.ic_sym_timer_24,
                        showChevron = false,
                        enabled = backgroundSync,
                        onClick = { dialog = ProfileDialog.SyncInterval },
                    )
                }
            }
            item {
                PreferenceSection(title = stringResource(R.string.maintenance)) {
                    Preference(
                        title = stringResource(R.string.browse_app_data_dir),
                        summary = DataManager.userDataDir.absolutePath,
                        icon = R.drawable.ic_sym_folder_24,
                        showChevron = false,
                        onClick = {
                            runCatching {
                                context.startActivity(buildDocumentsProviderIntent())
                            }.onFailure {
                                context.toast(R.string.browse_app_data_dir_failed)
                            }
                        },
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.reset),
                        summary = stringResource(R.string.reset_hint),
                        icon = R.drawable.ic_sym_settings_backup_restore_24,
                        showChevron = false,
                        onClick = {
                            val files = context.assets.list("shared")
                            if (files != null) dialog = ProfileDialog.Reset(files.toList())
                        },
                    )
                }
            }
        }
    }

    loading?.let { LoadingDialog(stringResource(it)) }

    when (val current = dialog) {
        ProfileDialog.ChangeDataPath -> PreferenceAlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.user_data_dir_change_hint)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        pickDataPath()
                    },
                ) {
                    Text(stringResource(R.string.select_another_directory))
                }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )

        ProfileDialog.SyncInterval -> SyncIntervalDialog(
            initial = syncInterval,
            onConfirm = { interval ->
                prefs.periodicBackgroundSyncInterval.setValue(interval)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        is ProfileDialog.Reset -> ResetDialog(
            files = current.files,
            onConfirm = { files ->
                val selected = current.files.filterIndexed { index, _ -> files[index] }
                dialog = null
                scope.launch {
                    loading = R.string.loading
                    val success =
                        withContext(Dispatchers.IO) {
                            selected.fold(true) { acc, asset ->
                                val destPath =
                                    DataManager.sharedDataDir.resolve(asset).absolutePath
                                ResourceUtils
                                    .copyFile("shared/$asset", destPath)
                                    .fold({ acc and true }, { acc and false })
                            }
                        }
                    loading = null
                    context.toast(if (success) R.string.reset_success else R.string.reset_failure)
                }
            },
            onDismiss = { dialog = null },
        )

        null -> Unit
    }
}

private fun backgroundSyncSummary(
    resources: Resources,
    enabled: Boolean,
    lastSyncTime: Long,
    lastSyncStatus: Boolean,
): String? {
    if (!enabled) return null
    val lastTime =
        if (lastSyncTime != 0L) {
            customFormatTimeInDefault("yyyy-MM-dd HH:mm", lastSyncTime)
        } else {
            "N/A"
        }
    val lastStatus =
        if (lastSyncTime != 0L) {
            resources.getString(if (lastSyncStatus) R.string.success else R.string.failure)
        } else {
            "N/A"
        }
    return resources.getString(R.string.periodic_background_sync_status, lastTime, lastStatus)
}

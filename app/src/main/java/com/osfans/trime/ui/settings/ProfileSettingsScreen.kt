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
import com.osfans.trime.data.sync.SyncBackendType
import com.osfans.trime.data.sync.SyncManager
import com.osfans.trime.ui.common.LoadingDialog
import com.osfans.trime.ui.main.MainViewModel
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceAlertDialog
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.main.NavigationRoute
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.SingleChoiceDialog
import com.osfans.trime.ui.preference.TextFieldPreference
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
    data object SyncBackend : ProfileDialog

    @Parcelize
    data object RestoreConfirm : ProfileDialog

    @Parcelize
    data class Reset(val files: List<String>) : ProfileDialog
}

@Composable
fun ProfileSettingsScreen(
    viewModel: MainViewModel,
    storageAccess: StorageAccess,
    onNavigate: (NavigationRoute) -> Unit,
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
    val syncBackendType by rememberPreferenceState(prefs.syncBackend)
    val githubOwner by rememberPreferenceState(prefs.githubOwner)
    val githubRepo by rememberPreferenceState(prefs.githubRepo)
    val webdavUrl by rememberPreferenceState(prefs.webdavUrl)
    val manualOnly by rememberPreferenceState(prefs.syncManualEnabled)
    val syncReady =
        remember(syncBackendType, githubOwner, githubRepo, webdavUrl) {
            when (syncBackendType) {
                SyncBackendType.OFF -> false
                SyncBackendType.GITHUB -> githubOwner.isNotBlank() && githubRepo.isNotBlank()
                SyncBackendType.WEBDAV -> webdavUrl.isNotBlank()
            }
        }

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

    fun testCloud() {
        scope.launch {
            loading = R.string.loading
            val result = runCatching { SyncManager.test() }
            loading = null
            result
                .onSuccess { context.toast(it) }
                .onFailure { context.toast(it.message ?: context.getString(R.string.sync_failed)) }
        }
    }

    fun uploadToCloud() {
        scope.launch {
            loading = R.string.sync_uploading
            val result = runCatching { SyncManager.uploadNow() }
            loading = null
            result
                .onSuccess { context.toast(context.getString(R.string.sync_uploaded, it)) }
                .onFailure {
                    Timber.w(it, "cloud upload failed")
                    context.toast(it.message ?: context.getString(R.string.sync_failed))
                }
        }
    }

    fun downloadFromCloud() {
        scope.launch {
            loading = R.string.sync_downloading
            val result = runCatching { SyncManager.downloadNow() }
            loading = null
            result
                .onSuccess { context.toast(context.getString(R.string.sync_restored, it)) }
                .onFailure {
                    Timber.w(it, "cloud restore failed")
                    context.toast(it.message ?: context.getString(R.string.sync_failed))
                }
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
                        title = stringResource(R.string.sync_backend),
                        summary = stringResource(syncBackendType.stringRes),
                        icon = R.drawable.ic_sym_sync_24,
                        onClick = { dialog = ProfileDialog.SyncBackend },
                    )
                    if (syncBackendType == SyncBackendType.GITHUB) {
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.githubOwner,
                            title = stringResource(R.string.sync_github_owner),
                            icon = R.drawable.ic_sym_folder_24,
                        )
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.githubRepo,
                            title = stringResource(R.string.sync_github_repo),
                            icon = R.drawable.ic_sym_folder_24,
                        )
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.githubBranch,
                            title = stringResource(R.string.sync_github_branch),
                            icon = R.drawable.ic_sym_numbers_24,
                        )
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.githubToken,
                            title = stringResource(R.string.sync_github_token),
                            message = stringResource(R.string.sync_github_token_hint),
                            icon = R.drawable.ic_sym_lightbulb_24,
                        )
                    }
                    if (syncBackendType == SyncBackendType.WEBDAV) {
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.webdavUrl,
                            title = stringResource(R.string.sync_webdav_url),
                            icon = R.drawable.ic_sym_folder_24,
                        )
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.webdavUser,
                            title = stringResource(R.string.sync_webdav_user),
                            icon = R.drawable.ic_sym_numbers_24,
                        )
                        PreferenceDivider()
                        TextFieldPreference(
                            delegate = prefs.webdavPassword,
                            title = stringResource(R.string.sync_webdav_password),
                            icon = R.drawable.ic_sym_lightbulb_24,
                        )
                    }
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.sync_selection),
                        summary = stringResource(
                            if (manualOnly) R.string.sync_mode_manual else R.string.sync_mode_auto,
                        ),
                        icon = R.drawable.ic_sym_folder_24,
                        onClick = { onNavigate(NavigationRoute.SyncSelection) },
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.sync_test),
                        icon = R.drawable.ic_sym_lightbulb_24,
                        showChevron = false,
                        enabled = syncReady,
                        onClick = ::testCloud,
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.sync_upload_now),
                        summary = if (syncReady) null else stringResource(R.string.sync_not_configured),
                        icon = R.drawable.ic_sym_sync_24,
                        showChevron = false,
                        enabled = syncReady,
                        onClick = ::uploadToCloud,
                    )
                    PreferenceDivider()
                    Preference(
                        title = stringResource(R.string.sync_restore_now),
                        summary = stringResource(R.string.sync_restore_hint),
                        icon = R.drawable.ic_sym_settings_backup_restore_24,
                        showChevron = false,
                        enabled = syncReady,
                        onClick = { dialog = ProfileDialog.RestoreConfirm },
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

        ProfileDialog.SyncBackend -> SingleChoiceDialog(
            title = stringResource(R.string.sync_backend),
            entries = SyncBackendType.entries.map { stringResource(it.stringRes) },
            selectedIndex = SyncBackendType.entries.indexOf(syncBackendType),
            emptyMessage = stringResource(R.string.sync_backend_off),
            onSelect = { index ->
                prefs.syncBackend.setValue(SyncBackendType.entries[index])
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        ProfileDialog.RestoreConfirm -> PreferenceAlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.sync_restore_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        downloadFromCloud()
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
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

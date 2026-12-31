/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.osfans.trime.R
import com.osfans.trime.data.sync.SyncBackendType
import com.osfans.trime.data.sync.SyncCredentials
import com.osfans.trime.data.sync.SyncManager
import com.osfans.trime.ui.preference.PreferenceAlertDialog
import com.osfans.trime.ui.preference.SecretTextField

/**
 * 后端类型与账号参数收在同一个弹窗：选定 GitHub 或 WebDAV 后直接填对应字段。
 */
@Composable
fun SyncBackendConfigDialog(
    initialType: SyncBackendType,
    initial: SyncCredentials,
    onConfirm: (SyncBackendType, SyncCredentials) -> Unit,
    onDismiss: () -> Unit,
) {
    var type by remember { mutableStateOf(initialType) }
    var creds by remember { mutableStateOf(initial) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val scope = rememberCoroutineScope()
    val trimmed =
        creds.copy(
            githubOwner = creds.githubOwner.trim(),
            githubRepo = creds.githubRepo.trim(),
            githubBranch = creds.githubBranch.trim().ifBlank { "main" },
            githubToken = creds.githubToken.trim(),
            webdavUrl = creds.webdavUrl.trim(),
        )

    fun runTest() {
        val backend = SyncManager.backendOf(type, trimmed)
        if (backend == null) {
            testResult = false to "请先填完整参数"
            return
        }
        testing = true
        testResult = null
        scope.launch {
            val result = runCatching { backend.test() }
            testing = false
            testResult =
                result.isSuccess to
                (result.getOrNull() ?: result.exceptionOrNull()?.message.orEmpty())
        }
    }

    PreferenceAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sync_backend)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SyncBackendType.entries
                        .filter { it != SyncBackendType.OFF }
                        .forEach { entry ->
                            BackendChip(
                                text = stringResource(entry.shortStringRes),
                                selected = type == entry,
                                onClick = { type = entry },
                                modifier = Modifier.weight(1f),
                            )
                        }
                }

                when (type) {
                    SyncBackendType.OFF -> Unit

                    SyncBackendType.GITHUB -> {
                        OutlinedTextField(
                            value = creds.githubOwner,
                            onValueChange = { creds = creds.copy(githubOwner = it) },
                            label = { Text(stringResource(R.string.sync_github_owner)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = creds.githubRepo,
                            onValueChange = { creds = creds.copy(githubRepo = it) },
                            label = { Text(stringResource(R.string.sync_github_repo)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = creds.githubBranch,
                            onValueChange = { creds = creds.copy(githubBranch = it) },
                            label = { Text(stringResource(R.string.sync_github_branch)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SecretTextField(
                            value = creds.githubToken,
                            onValueChange = { creds = creds.copy(githubToken = it) },
                            label = stringResource(R.string.sync_github_token),
                        )
                        Text(
                            text = stringResource(R.string.sync_github_token_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    SyncBackendType.WEBDAV -> {
                        OutlinedTextField(
                            value = creds.webdavUrl,
                            onValueChange = { creds = creds.copy(webdavUrl = it) },
                            label = { Text(stringResource(R.string.sync_webdav_url)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = creds.webdavUser,
                            onValueChange = { creds = creds.copy(webdavUser = it) },
                            label = { Text(stringResource(R.string.sync_webdav_user)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SecretTextField(
                            value = creds.webdavPassword,
                            onValueChange = { creds = creds.copy(webdavPassword = it) },
                            label = stringResource(R.string.sync_webdav_password),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !testing && type != SyncBackendType.OFF,
                        onClick = ::runTest,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 32.dp),
                    ) {
                        Text(stringResource(if (testing) R.string.sync_testing else R.string.sync_test))
                    }
                    testResult?.let { (ok, message) ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(
                    enabled = initialType != SyncBackendType.OFF,
                    onClick = { onConfirm(SyncBackendType.OFF, creds) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 32.dp).align(Alignment.Start),
                ) {
                    Text(
                        text = stringResource(R.string.sync_disable),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        type,
                        creds.copy(
                            githubOwner = creds.githubOwner.trim(),
                            githubRepo = creds.githubRepo.trim(),
                            githubBranch = creds.githubBranch.trim().ifBlank { "main" },
                            githubToken = creds.githubToken.trim(),
                            webdavUrl = creds.webdavUrl.trim(),
                        ),
                    )
                },
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/** 紧凑版单选标签：水平内距比 M3 FilterChip 小，三个标签一行能放下。 */
@Composable
private fun BackendChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(percent = 50),
        color = if (selected) colors.secondaryContainer else Color.Transparent,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, if (selected) Color.Transparent else colors.outlineVariant),
        modifier = modifier.height(32.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

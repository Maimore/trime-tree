/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.osfans.trime.R
import com.osfans.trime.data.sync.SyncBackendType
import com.osfans.trime.data.sync.SyncCredentials
import com.osfans.trime.data.sync.SyncManager
import com.osfans.trime.ui.preference.SecretTextField
import kotlinx.coroutines.launch

private val BOTTOM_BUTTON_HEIGHT = 36.dp
private const val TOKEN_PAGE_URL = "https://github.com/settings/tokens"

/**
 * 后端类型与账号参数收在同一个弹窗：选定 GitHub 或 WebDAV 后直接填对应字段。
 * 自绘容器以便把「停用同步」放到按钮行最左侧。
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
    val viewportHeight = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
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

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = stringResource(R.string.sync_backend),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier.heightIn(max = viewportHeight).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            val hintRaw = stringResource(R.string.sync_github_token_hint).replace("%1\$s", TOKEN_PAGE_URL)
                            val hintText =
                                buildAnnotatedString {
                                    val idx = hintRaw.indexOf(TOKEN_PAGE_URL)
                                    if (idx < 0) return@buildAnnotatedString append(hintRaw)
                                    append(hintRaw.substring(0, idx))
                                    withLink(
                                        LinkAnnotation.Url(
                                            TOKEN_PAGE_URL,
                                            TextLinkStyles(
                                                SpanStyle(
                                                    color = MaterialTheme.colorScheme.primary,
                                                    textDecoration = TextDecoration.Underline,
                                                ),
                                            ),
                                        ),
                                    ) {
                                        append(TOKEN_PAGE_URL)
                                    }
                                    append(hintRaw.substring(idx + TOKEN_PAGE_URL.length))
                                }
                            SelectionContainer {
                                Text(
                                    text = hintText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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
                        OutlinedButton(
                            enabled = !testing && type != SyncBackendType.OFF,
                            onClick = ::runTest,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            modifier = Modifier.height(BOTTOM_BUTTON_HEIGHT),
                        ) {
                            Text(
                                text = stringResource(if (testing) R.string.sync_testing else R.string.sync_test),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        testResult?.let { (ok, message) ->
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        enabled = initialType != SyncBackendType.OFF,
                        onClick = { onConfirm(SyncBackendType.OFF, creds) },
                        colors =
                            ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        modifier = Modifier.height(BOTTOM_BUTTON_HEIGHT),
                    ) {
                        Text(
                            text = stringResource(R.string.sync_disable),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(BOTTOM_BUTTON_HEIGHT),
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    TextButton(
                        onClick = { onConfirm(type, trimmed) },
                        modifier = Modifier.height(BOTTOM_BUTTON_HEIGHT),
                    ) {
                        Text(stringResource(R.string.ok))
                    }
                }
            }
        }
    }
}

/** 后端单选标签：按内容等分铺满一行，胶囊形。 */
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

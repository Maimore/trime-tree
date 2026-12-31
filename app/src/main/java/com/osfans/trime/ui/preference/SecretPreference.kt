/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.data.prefs.SecretStore

/**
 * 令牌 / 密码这类敏感值：列表里只显示掩码，编辑时默认掩码显示，可临时切换明文，
 * 落盘前经 SecretStore 加密。
 */
@Composable
fun SecretPreference(
    delegate: PreferenceDelegate<String>,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    val state = rememberPreferenceState(delegate)
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val plain = remember(state.value) { SecretStore.decrypt(state.value) }

    Preference(
        title = title,
        summary = if (plain.isEmpty()) stringResource(R.string.secret_not_set) else SECRET_MASK,
        icon = icon,
        enabled = enabled,
        modifier = modifier,
        showChevron = false,
        onClick = { showDialog = true },
    )

    if (showDialog) {
        SecretValueDialog(
            title = title,
            initial = plain,
            message = message,
            onConfirm = { value ->
                val encrypted = SecretStore.encrypt(value)
                delegate.setValue(encrypted)
                state.value = encrypted
                showDialog = false
            },
            onDismiss = { showDialog = false },
        )
    }
}

private const val SECRET_MASK = "••••••••"

@Composable
private fun SecretValueDialog(
    title: String,
    initial: String,
    message: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    var visible by rememberSaveable { mutableStateOf(false) }

    PreferenceAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                message?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                SecretTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = title,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.trim()) }) {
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

/** 掩码输入框，供单个弹窗里组合多个敏感字段。 */
@Composable
fun SecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Text(
                    text = stringResource(if (visible) R.string.secret_hide else R.string.secret_show),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

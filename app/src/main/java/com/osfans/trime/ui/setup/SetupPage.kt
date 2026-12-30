/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.setup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import com.osfans.trime.R
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.util.InputMethodUtils

enum class SetupPage {
    Mode,
    Enable,
    Select,
    ;

    fun getStepText(context: Context) = context.getText(
        when (this) {
            Mode -> R.string.setup__step_one
            Enable -> R.string.setup__step_two
            Select -> R.string.setup__step_three
        },
    )

    fun getHintTextRes() = when (this) {
        Mode -> R.string.setup__all_files_hint
        Enable -> R.string.setup__enable_ime_hint
        Select -> R.string.setup__select_ime_hint
    }

    fun getButtonText(context: Context) = context.getText(
        when (this) {
            Mode -> R.string.setup__grant_all_files
            Enable -> R.string.setup__enable_ime
            Select -> R.string.setup__select_ime
        },
    )

    fun getButtonAction(activity: ComponentActivity) {
        when (this) {
            Mode -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    activity.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${activity.packageName}"),
                        ),
                    )
                } else {
                    ActivityCompat.requestPermissions(
                        activity,
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        SetupActivity.STORAGE_PERMISSION_REQUEST,
                    )
                }
            }
            Enable -> InputMethodUtils.showImeEnablerActivity(activity)
            Select -> InputMethodUtils.showImePicker()
        }
    }

    fun showActionButton(): Boolean = true

    fun isDone() = when (this) {
        Mode -> UserDataManager.isStorageChoiceDone()
        Enable -> InputMethodUtils.checkIsTrimeEnabled()
        Select -> InputMethodUtils.checkIsTrimeSelected()
    }

    companion object {
        fun hasUndonePage() = entries.any { !it.isDone() }

        fun firstUndonePage() = entries.firstOrNull { !it.isDone() }
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.setup

import android.content.Context
import androidx.fragment.app.FragmentActivity
import com.osfans.trime.R
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.util.InputMethodUtils

enum class SetupPage {
    Mode,
    Enable,
    Select,
    ;

    fun getStepText(context: Context) = when (this) {
        Mode -> "存储权限"
        Enable -> context.getText(R.string.setup__step_two)
        Select -> context.getText(R.string.setup__step_three)
    }

    fun getHintText(context: Context) = when (this) {
        Mode ->
            "Rime 配置直接存放在外部存储的 rime 文件夹（/storage/emulated/0/rime），" +
                "文件管理器与电脑都能直接读写。为此需要授予「所有文件访问权限」。"

        Enable -> context.getText(R.string.setup__enable_ime_hint)

        Select -> context.getText(R.string.setup__select_ime_hint)
    }

    fun getButtonText(context: Context) = when (this) {
        Mode -> "授予存储权限"
        Enable -> context.getText(R.string.setup__enable_ime)
        Select -> context.getText(R.string.setup__select_ime)
    }

    fun getButtonAction(activity: FragmentActivity) {
        when (this) {
            Mode -> (activity as SetupActivity).grantStorageAccess()
            Enable -> InputMethodUtils.showImeEnablerActivity(activity)
            Select -> InputMethodUtils.showImePicker()
        }
    }

    fun showActionButton(): Boolean = true

    fun isDone() = when (this) {
        Mode -> UserDataManager.hasAllFilesAccess()
        Enable -> InputMethodUtils.checkIsTrimeEnabled()
        Select -> InputMethodUtils.checkIsTrimeSelected()
    }

    companion object {
        fun SetupPage.isLastPage() = this == entries.last()

        fun Int.isLastPage() = this == entries.size - 1

        fun hasUndonePage() = entries.any { !it.isDone() }

        fun firstUndonePage() = entries.firstOrNull { !it.isDone() }
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceScreen
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateFragment

class ClipboardSettingsFragment :
    PreferenceDelegateFragment(AppPrefs.defaultInstance().clipboard) {
    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        // 草稿箱上限排在剪贴板各项之后。先把它取下，插入「草稿箱」分组标题，
        // 再把它放回标题下面，把剪贴板历史设置和草稿箱设置在视觉上分开。
        val draftKey = AppPrefs.Clipboard.DRAFT_MAX_SIZE
        val draftPref = screen.findPreference<Preference>(draftKey) ?: return
        val category =
            PreferenceCategory(screen.context).apply {
                setTitle(R.string.draft_title)
                isIconSpaceReserved = false
            }
        screen.removePreference(draftPref)
        screen.addPreference(category)
        screen.addPreference(draftPref)
    }
}

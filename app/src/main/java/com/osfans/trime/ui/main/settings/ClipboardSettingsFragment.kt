/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateFragment

class ClipboardSettingsFragment :
    PreferenceDelegateFragment(AppPrefs.defaultInstance().clipboard) {
    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        // 只在草稿箱上限前面插一条分隔线，不取下、不重建任何原有设置项。
        // 原有设置项保持创建时的层级和状态，避免摘除再挂回后数字输入项失效。
        val draftKey = AppPrefs.Clipboard.DRAFT_MAX_SIZE
        val draftPref = screen.findPreference<Preference>(draftKey) ?: return
        val draftOrder = draftPref.order
        val divider =
            Preference(screen.context).apply {
                layoutResource = R.layout.preference_divider
                isSelectable = false
                isPersistent = false
                isIconSpaceReserved = false
                key = DIVIDER_KEY
                // 用草稿项原来的 order，草稿项让到它后面一格，
                // 添加时分隔线按 order 正好排在草稿项前面。
                order = draftOrder
            }
        draftPref.order = draftOrder + 1
        screen.addPreference(divider)
    }

    private companion object {
        const val DIVIDER_KEY = "draft_divider"
    }
}
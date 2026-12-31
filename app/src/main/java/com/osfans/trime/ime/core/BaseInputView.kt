/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.annotation.SuppressLint
import android.content.res.Resources
import android.view.ContextThemeWrapper
import android.view.View
import android.view.WindowInsets
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.core.KeyModifier
import com.osfans.trime.core.KeyModifiers
import com.osfans.trime.core.KeyValue
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.core.data.CharSpelling
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.data.theme.ThemePrefs
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.feedback.InputFeedbackManager
import com.osfans.trime.util.AppUtils
import com.osfans.trime.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.dimensions.dp
import splitties.views.dsl.core.withTheme
import timber.log.Timber
import java.io.File
import kotlin.math.max

abstract class BaseInputView(
    val service: TrimeInputMethodService,
    val rime: RimeConnection,
    val scope: ThemeScope,
) : ConstraintLayout(service) {
    /** The theme config; geometry is theme-scoped, colors go through [scope.colors]. */
    val theme: Theme
        get() = scope.theme

    protected abstract fun handleRimeMessage(it: RimeMessage<*>)

    private var messageHandlerJob: Job? = null

    private fun setupRimeMessageHandler() {
        messageHandlerJob =
            service.lifecycleScope.launch {
                rime.run { messageFlow }.collect {
                    handleRimeMessage(it)
                }
            }
    }

    var handleMessages = false
        set(value) {
            field = value
            if (field) {
                if (messageHandlerJob == null) {
                    setupRimeMessageHandler()
                }
            } else {
                messageHandlerJob?.cancel()
                messageHandlerJob = null
            }
        }

    val themedContext = context.withTheme(android.R.style.Theme_DeviceDefault_Settings)

    private var candidateActionMenu: CandidateActionPopup? = null

    /** 长按候选：只让 UI 高亮跟过去，不改引擎选中项。 */
    protected open fun onCandidateTransientHighlight(idx: Int, global: Boolean) = Unit

    /** 长按菜单关闭后，UI 高亮回落到引擎值。 */
    protected open fun onCandidateActionMenuDismissed() = Unit

    fun showCandidateActionMenu(idx: Int, text: String, view: View, global: Boolean) {
        candidateActionMenu?.dismiss()
        candidateActionMenu = null
        service.lifecycleScope.launch {
            InputFeedbackManager.keyPressVibrate(view, longPress = true)
            // 长按哪一项，候选高亮就跟到哪一项。
            onCandidateTransientHighlight(idx, global)
            // 只有单字查得到拆分与读音；词组不显示这两行。
            val info = mutableListOf<Pair<Int, String>>()
            CharSpelling.find(text)?.let { entry ->
                val wubi = listOf(entry.code, entry.roots)
                    .filter { it.isNotEmpty() }
                    .joinToString("｜")
                if (wubi.isNotEmpty()) info += R.string.candidate_menu_wubi to wubi
                if (entry.readings.isNotEmpty()) {
                    info += R.string.candidate_menu_pinyin to entry.readings.joinToString("｜")
                }
            }
            val actions = listOf(
                CandidateActionPopup.Action(R.string.candidate_move_top, R.drawable.ic_baseline_push_pin_24) {
                    sortCandidate(idx, global, KEY_PIN)
                },
                CandidateActionPopup.Action(R.string.candidate_move_up, R.drawable.ic_baseline_arrow_back_24) {
                    sortCandidate(idx, global, KEY_MOVE_UP)
                },
                CandidateActionPopup.Action(R.string.candidate_move_down, R.drawable.ic_baseline_arrow_forward_24) {
                    sortCandidate(idx, global, KEY_MOVE_DOWN)
                },
                CandidateActionPopup.Action(R.string.candidate_reset_order, R.drawable.ic_baseline_refresh_reversed_24) {
                    sortCandidate(idx, global, KEY_RESET)
                },
                CandidateActionPopup.Action(R.string.block_this_word, R.drawable.ic_baseline_visibility_off_24) {
                    blockCandidate(text)
                },
                CandidateActionPopup.Action(R.string.create_word, R.drawable.ic_baseline_add_24) {
                    launchCreateWord()
                },
            )
            // 用与系统菜单同一套主题，字号、行高、底色才对得上
            val menuContext = ContextThemeWrapper(themedContext, R.style.Theme_TrimeAppTheme)
            // 候选列表会随高亮重排，定位基准改用它所在的列表容器，弹层不会跟着跳。
            val host = (view.parent as? View) ?: view
            val popup = CandidateActionPopup(
                menuContext,
                view,
                info,
                actions,
                theme.fonts.comment,
                positionView = host,
                positionOffset = intArrayOf(view.left, view.top, view.width, view.height),
            )
            popup.onDismiss = {
                onCandidateActionMenuDismissed()
                candidateActionMenu = null
            }
            candidateActionMenu = popup.apply { show() }
        }
    }

    /** 先把高亮落到被长按的候选，再下 ctrl 调序命令交给 lua 处理。 */
    private fun sortCandidate(idx: Int, global: Boolean, keyCode: Int) {
        rime.runIfReady {
            highlightCandidate(idx, global)
            processKey(KeyValue(keyCode), KeyModifiers(KeyModifier.Control))
        }
    }

    private fun blockCandidate(text: String) {
        if (text.isBlank()) return
        service.lifecycleScope.launch {
            // null = 写入失败；true = 本来就在列表里；false = 本次新写入
            val alreadyBlocked = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(UserDataManager.userDataDir, "blacklist.txt")
                    val lines = if (file.exists()) file.readLines() else emptyList()
                    val exists = lines.any {
                        val word = it.split("\t").lastOrNull().orEmpty().trim()
                        it.trim() == text || word == text
                    }
                    if (!exists) {
                        if (file.exists() &&
                            file.readText().isNotBlank() &&
                            !file.readText().endsWith("\n")
                        ) {
                            file.appendText("\n")
                        }
                        file.appendText("$text\n")
                    }
                    exists
                }.getOrNull()
            }
            val name = if (text.length > 12) "${text.take(12)}…" else text
            when (alreadyBlocked) {
                null -> Timber.w("blockCandidate failed: $text")
                true -> themedContext.toast(themedContext.getString(R.string.blocked_word_exists_fmt, name))
                false -> themedContext.toast(themedContext.getString(R.string.blocked_word_done_fmt, name))
            }
        }
    }

    /** 造词复用剪贴板编辑页，输入法窗口内的输入框接不住自己的键盘。 */
    private fun launchCreateWord() = AppUtils.launchCreateWord(service)

    private val navBarBackground by ThemeManager.prefs.navbarBackground

    private val navBarFrameHeight: Int
        get() {
            @SuppressLint("DiscouragedApi")
            val resId = resources.getIdentifier("navigation_bar_frame_height", "dimen", "android")
            return try {
                resources.getDimensionPixelSize(resId)
            } catch (_: Resources.NotFoundException) {
                dp(FALLBACK_NAVBAR_HEIGHT)
            }
        }

    private val ignoreSystemGestureInsets by AppPrefs.defaultInstance().advanced.ignoreSystemGestureInsets

    protected fun getNavBarBottomInset(windowInsets: WindowInsets): Int {
        if (navBarBackground != ThemePrefs.NavbarBackground.FULL) {
            return 0
        }
        val insets = WindowInsetsCompat.toWindowInsetsCompat(windowInsets)
        val navBars = WindowInsetsCompat.Type.navigationBars()
        val gestures = WindowInsetsCompat.Type.systemGestures() or
            WindowInsetsCompat.Type.mandatorySystemGestures()
        return if (ignoreSystemGestureInsets) {
            // check gestures insets and ignore them when it greater than zero
            val gesturesBottom = insets.getInsets(gestures).bottom
            val navBarsBottom = insets.getInsets(navBars).bottom
            if (gesturesBottom > 0) 0 else navBarsBottom
        } else {
            val insetsBottom = insets.getInsets(navBars or gestures).bottom
            if (insetsBottom > 0) max(insetsBottom, navBarFrameHeight) else insetsBottom
        }
    }

    fun dismissCandidateActionMenu() {
        candidateActionMenu?.dismiss()
        candidateActionMenu = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // on API 35+, we must call requestApplyInsets() manually after replacing views,
        // otherwise View#onApplyWindowInsets won't be called. ¯\_(ツ)_/¯
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        handleMessages = false
        dismissCandidateActionMenu()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val FALLBACK_NAVBAR_HEIGHT = 16
        private const val KEY_MOVE_UP = 0x6A
        private const val KEY_MOVE_DOWN = 0x6B
        private const val KEY_RESET = 0x6C
        private const val KEY_PIN = 0x70
    }
}

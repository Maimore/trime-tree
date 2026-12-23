/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.content.res.Resources
import android.os.Build
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.core.KeyModifier
import com.osfans.trime.core.KeyModifiers
import com.osfans.trime.core.KeyValue
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.data.theme.ThemePrefs
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.data.userdict.UserPhraseStore
import com.osfans.trime.ime.feedback.InputFeedbackManager
import com.osfans.trime.util.item
import com.osfans.trime.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.dimensions.dp
import splitties.resources.styledColor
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

    private var candidateActionMenu: PopupMenu? = null

    fun showCandidateActionMenu(idx: Int, text: String, view: View, global: Boolean) {
        candidateActionMenu?.dismiss()
        candidateActionMenu = null
        service.lifecycleScope.launch {
            InputFeedbackManager.keyPressVibrate(view, longPress = true)
            val iconTint = themedContext.styledColor(android.R.attr.colorControlNormal)
            candidateActionMenu =
                PopupMenu(themedContext, view).apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        menu.setGroupDividerEnabled(true)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        setForceShowIcon(true)
                    }
                    menu.item(R.string.candidate_move_top, R.drawable.ic_baseline_push_pin_24, iconTint) {
                        sortCandidate(idx, global, KEY_PIN)
                    }
                    menu.item(R.string.candidate_move_up, R.drawable.ic_baseline_arrow_back_24, iconTint) {
                        sortCandidate(idx, global, KEY_MOVE_UP)
                    }
                    menu.item(R.string.candidate_move_down, R.drawable.ic_baseline_arrow_forward_24, iconTint) {
                        sortCandidate(idx, global, KEY_MOVE_DOWN)
                    }
                    menu.item(R.string.candidate_reset_order, R.drawable.ic_baseline_refresh_reversed_24, iconTint) {
                        sortCandidate(idx, global, KEY_RESET)
                    }
                    menu.item(R.string.block_this_word, R.drawable.ic_baseline_visibility_off_24, iconTint) {
                        blockCandidate(text)
                    }
                    menu.item(R.string.create_word, R.drawable.ic_baseline_add_24, iconTint) {
                        showCreateWordDialog()
                    }
                    menu.add(GROUP_FORGET, 0, 0, R.string.forget_this_word)
                        .setIcon(R.drawable.ic_baseline_delete_24)
                        .apply { iconTintList = ColorStateList.valueOf(iconTint) }
                        .setOnMenuItemClickListener {
                            rime.runIfReady { deleteCandidate(idx, global) }
                            true
                        }
                    setOnDismissListener {
                        candidateActionMenu = null
                    }
                    show()
                }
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
                        if (file.exists() && file.readText().isNotBlank() &&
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

    /**
     * 造词：编码和字词都要自己填，不能用已有候选预填。
     * 结果写在弹窗标题下的灰字里，不弹 toast，提交后弹窗不关。
     */
    private fun showCreateWordDialog() {
        val ctx = themedContext
        val status =
            TextView(ctx).apply {
                setTextColor(ctx.styledColor(android.R.attr.textColorSecondary))
                textSize = 12f
                setPadding(0, dp(8), 0, 0)
                visibility = View.GONE
            }
        val codeInput =
            EditText(ctx).apply {
                hint = ctx.getString(R.string.create_word_code_hint)
                inputType = InputType.TYPE_CLASS_TEXT
                setSingleLine(true)
            }
        val wordInput =
            EditText(ctx).apply {
                hint = ctx.getString(R.string.create_word_word_hint)
                inputType = InputType.TYPE_CLASS_TEXT
                setSingleLine(true)
            }
        val container =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), 0, dp(20), 0)
                addView(codeInput)
                addView(wordInput)
                addView(status)
            }
        val dialog =
            AlertDialog
                .Builder(ctx)
                .setTitle(R.string.create_word)
                .setView(container)
                .setPositiveButton(R.string.ok, null)
                .setNegativeButton(R.string.cancel, null)
                .create()
        // 校验不过就停在弹窗里，所以不能走 setPositiveButton 的默认关闭
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                submitPhrase(codeInput, wordInput, status)
            }
        }
        service.showDialog(dialog)
    }

    private fun submitPhrase(codeInput: EditText, wordInput: EditText, status: TextView) {
        service.lifecycleScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    UserPhraseStore.save(wordInput.text.toString(), codeInput.text.toString())
                }
            val ctx = themedContext
            status.visibility = View.VISIBLE
            when (result) {
                is UserPhraseStore.Result.Saved -> {
                    status.text = ctx.getString(R.string.create_word_saved)
                    codeInput.setText("")
                    wordInput.setText("")
                }
                is UserPhraseStore.Result.Duplicated ->
                    status.text = ctx.getString(R.string.create_word_exists_fmt, result.word)
                is UserPhraseStore.Result.Rejected ->
                    status.text =
                        ctx.getString(
                            when (result.reason) {
                                UserPhraseStore.Reason.EMPTY_WORD -> R.string.create_word_empty
                                UserPhraseStore.Reason.TOO_LONG -> R.string.create_word_too_long
                                UserPhraseStore.Reason.BAD_CODE -> R.string.create_word_bad_code
                            },
                        )
                UserPhraseStore.Result.Failed -> status.text = ctx.getString(R.string.create_word_failed)
            }
        }
    }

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
        private const val GROUP_FORGET = 1
        private const val KEY_MOVE_UP = 0x6A
        private const val KEY_MOVE_DOWN = 0x6B
        private const val KEY_RESET = 0x6C
        private const val KEY_PIN = 0x70
    }
}

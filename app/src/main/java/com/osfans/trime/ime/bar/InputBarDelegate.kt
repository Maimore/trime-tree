/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar

import android.os.Build
import android.util.Size
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.ViewAnimator
import android.widget.inline.InlineContentView
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.core.Candidates
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.clip.ClipboardEntity
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.ui.AlwaysUi
import com.osfans.trime.ime.bar.ui.CandidateUi
import com.osfans.trime.ime.bar.ui.TabUi
import com.osfans.trime.ime.bar.ui.ToolButton
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.candidates.compact.CompactCandidateDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.KeyBehavior
import com.osfans.trime.ime.keyboard.KeyboardPage
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import com.osfans.trime.ui.main.ClipEditActivity
import com.osfans.trime.util.AppUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.min

class InputBarDelegate(override val di: DI) :
    DIAware,
    InputBroadcastReceiver {
    private val context: ContextThemeWrapper by instance()
    private val service: TrimeInputMethodService by instance()
    private val scope: ThemeScope by instance()
    private val theme: Theme get() = scope.theme
    private val navigator: InputNavigator by instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by instance()

    private val keyboardPage: KeyboardPage by instance()

    private var uiScale = 1f
    private val candidate: CompactCandidateDelegate by instance()
    private val rime: RimeConnection by instance()

    val themedHeight = theme.style.run { candidateViewHeight + commentHeight }

    private val prefs = AppPrefs.defaultInstance()

    private val clipboardSuggestion by prefs.clipboard.clipboardSuggestion

    private val clipboardSuggestionTimeout by prefs.clipboard.clipboardSuggestionTimeout

    private val clipboardMaskSensitive by prefs.clipboard.clipboardMaskSensitive

    private var clipboardTimeoutJob: Job? = null

    private var isClipboardFresh: Boolean = false
    private var isInlineSuggestionPresent: Boolean = false

    @Keep
    private val onClipboardUpdateListener = ClipboardHelper.OnClipboardUpdateListener {
        if (!clipboardSuggestion) return@OnClipboardUpdateListener
        service.lifecycleScope.launch {
            if (it.text.isEmpty()) {
                isClipboardFresh = false
            } else {
                alwaysUi.clipboardUi.text.text = if (it.sensitive && clipboardMaskSensitive) {
                    ClipboardEntity.BULLET.repeat(min(42, it.text.length))
                } else {
                    it.text.take(42)
                }
                isClipboardFresh = true
                launchClipboardTimeoutJob()
            }
            evalAlwaysUiState()
        }
    }

    private fun launchClipboardTimeoutJob() {
        clipboardTimeoutJob?.cancel()
        val timeout = clipboardSuggestionTimeout * 1000L
        if (timeout < 0L) return
        clipboardTimeoutJob = service.lifecycleScope.launch {
            delay(timeout)
            isClipboardFresh = false
            clipboardTimeoutJob = null
            evalAlwaysUiState()
        }
    }

    private fun evalAlwaysUiState() {
        val newState =
            when {
                isClipboardFresh -> AlwaysUi.State.Clipboard
                isInlineSuggestionPresent -> AlwaysUi.State.InlineSuggestion
                else -> AlwaysUi.State.Toolbar
            }
        if (newState == alwaysUi.currentState) return
        alwaysUi.updateState(newState)
    }

    private val swipeDownHideKeyboardCallback: ((KeyBehavior) -> Unit) = { d ->
        if (d == KeyBehavior.SWIPE_DOWN) {
            service.requestHideSelf(0)
        }
    }

    private val alwaysUi: AlwaysUi by lazy {
        AlwaysUi(context, scope) { action ->
            // A touch that started on the toolbar can finish after candidates replace it.
            // ViewAnimator keeps that touch target even when its child becomes GONE.
            if (barStateMachine.currentState != InputBarStateMachine.State.Always) return@AlwaysUi
            if (action.isNotEmpty()) {
                // 主题里自定义到工具栏的 Keyboard_* 钮：进自定义键盘后 bar 切成统一返回条。
                // 中英切换、默认/回切/前后切换只是换键盘，不算进自定义键盘，不该出返回钮。
                if (shouldEnterCustomKeyboard(action)) enterCustomKeyboard()
                commonKeyboardActionListener.listener.onAction(theme.resolveAction(action))
            } else {
                navigator.open(InputRoute.Switches)
            }
        }.apply {
            hideKeyboardButton.apply {
                setOnClickListener { service.requestHideSelf(0) }
                onSwipe = swipeDownHideKeyboardCallback
            }
            clipboardUi.suggestionView.apply {
                setOnClickListener {
                    val content = ClipboardHelper.lastEntity?.text
                    content?.let { service.commitText(it) }
                    dismissClipboardSuggestion()
                }
                setOnLongClickListener {
                    ClipboardHelper.lastEntity?.let {
                        AppUtils.launchClipEdit(context, it.id, ClipEditActivity.FROM_CLIPBOARD)
                    }
                    true
                }
            }
            clipboardUi.dismiss.setOnClickListener {
                dismissClipboardSuggestion()
            }
        }
    }

    private fun dismissClipboardSuggestion() {
        clipboardTimeoutJob?.cancel()
        clipboardTimeoutJob = null
        isClipboardFresh = false
        evalAlwaysUiState()
    }

    private val candidateUi by lazy {
        CandidateUi(context, scope, candidate.view).apply {
            unrollButton.apply {
                onSwipe = swipeDownHideKeyboardCallback
            }
        }
    }

    private val tabUi by lazy {
        TabUi(context, scope)
    }

    private val barStateMachine =
        InputBarStateMachine.new {
            switchUiByState(it)
        }

    private fun initUnrollButton() {
        candidateUi.unrollButton.setOnClickListener {
            navigator.open(InputRoute.Candidates)
        }
        candidateUi.unrollButton.setIcon(R.drawable.ic_baseline_expand_more_24)
    }

    init {
        initUnrollButton()
        candidate.onCanExpandChanged = { enabled ->
            candidateUi.unrollButton.visibility = if (enabled) View.VISIBLE else View.INVISIBLE
        }
    }

    override fun onCandidateListUpdate(data: Candidates.Bulk) {
        barStateMachine.push(
            InputBarStateMachine.TransitionEvent.CandidatesUpdated,
            InputBarStateMachine.BooleanKey.CandidateEmpty to data.candidates.isEmpty(),
        )
    }

    private fun switchUiByState(state: InputBarStateMachine.State) {
        val index = state.ordinal
        if (view.displayedChild == index) return
        val new = view.getChildAt(index)
        if (new != tabUi.root) {
            tabUi.setBackButtonOnClickListener { }
            tabUi.setTitle("")
            tabUi.removeExternal()
        }
        view.displayedChild = index
    }

    val view by lazy {
        ViewAnimator(context).apply {
            background =
                scope.decorDrawable(
                    "candidate_background",
                    "candidate_border_color",
                    dp(theme.style.candidateBorder),
                    dp(theme.style.candidateBorderRound),
                )
            add(alwaysUi.root, lParams(matchParent, matchParent))
            add(candidateUi.root, lParams(matchParent, matchParent))
            add(tabUi.root, lParams(matchParent, matchParent))

            evalAlwaysUiState()
            ClipboardHelper.addOnUpdateListener(onClipboardUpdateListener)
            syncToolbarOptionStates()
        }
    }

    fun setFloatingActive(active: Boolean) {
        alwaysUi.setFloatingActive(active)
    }

    /** Restyles the bar after a scheme switch without rebuilding its views. */

    // 这些 Keyboard_* 只是切键盘状态（中英、默认、回切、前后切换），不进统一返回。
    private val nonCustomKeyboardTargets = setOf(
        "ascii",
        "default",
        "last",
        "last_lock",
        "next",
        "prior",
    )

    private var customKeyboardBar = false

    private fun shouldEnterCustomKeyboard(action: String): Boolean {
        if (!action.startsWith("Keyboard_")) return false
        return action.removePrefix("Keyboard_") !in nonCustomKeyboardTargets
    }

    // 统一返回条右侧的折叠键盘钮。
    private val customKeyboardHideButton by lazy {
        ToolButton(context, R.drawable.ic_baseline_arrow_drop_down_24, scope).apply {
            setOnClickListener { service.requestHideSelf(0) }
            onSwipe = swipeDownHideKeyboardCallback
        }
    }

    private fun dpBarTool(): Int = context.dp((themedHeight * uiScale).toInt())

    // 统一返回条：靠右的折叠键盘钮（返回箭头由 TabUi 的返回钮负责）。
    private val customKeyboardBarTools by lazy {
        ConstraintLayout(context).apply {
            addView(
                customKeyboardHideButton,
                ConstraintLayout.LayoutParams(dpBarTool(), dpBarTool()).apply {
                    endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                    topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                },
            )
            customKeyboardHideButton.applyFloatingScale(uiScale)
        }
    }

    // 进自定义键盘：和菜单页/剪贴板页用同一条 Tab 行 —— 左边返回，右边折叠键盘，中间留空。
    private fun enterCustomKeyboard() {
        customKeyboardBar = true
        showCustomKeyboardBar()
    }

    private fun showCustomKeyboardBar() {
        // 标题留空，只留返回箭头；external 拿掉标题后的整段宽度，折叠钮贴右。
        tabUi.setTitle("")
        tabUi.setBackButtonOnClickListener { returnFromCustomKeyboard() }
        tabUi.removeExternal()
        tabUi.addExternal(customKeyboardBarTools, showTitle = true)
        barStateMachine.push(InputBarStateMachine.TransitionEvent.PageWithBarShown)
    }

    private fun leaveCustomKeyboardBar() {
        customKeyboardBar = false
        tabUi.setBackButtonOnClickListener { }
        tabUi.setTitle("")
        tabUi.removeExternal()
    }

    private fun returnFromCustomKeyboard() {
        leaveCustomKeyboardBar()
        keyboardPage.switchKeyboard(".last")
        barStateMachine.push(InputBarStateMachine.TransitionEvent.PageHidden)
    }

    // 悬浮卡缩放：工具栏、候选栏（含展开钮）、Tab 标题统一按同一比例缩。
    fun applyFloatingScale(scale: Float) {
        if (uiScale == scale) return
        uiScale = scale
        alwaysUi.applyFloatingScale(scale)
        candidateUi.applyFloatingScale(scale)
        tabUi.applyFloatingScale(scale)
        candidate.applyFloatingScale()
        // 触发 lazy 创建：容器若还没建，LP 会直接按新系数算；已建则这里改 LP。
        customKeyboardHideButton.applyFloatingScale(scale)
        customKeyboardBarTools.requestLayout()
        val barToolSize = dpBarTool()
        (customKeyboardHideButton.layoutParams as? ConstraintLayout.LayoutParams)?.let {
            it.width = barToolSize
            it.height = barToolSize
        }
        customKeyboardBarTools.requestLayout()
    }

    fun refreshColors() {
        view.background =
            scope.decorDrawable(
                "candidate_background",
                "candidate_border_color",
                context.dp(theme.style.candidateBorder),
                context.dp(theme.style.candidateBorderRound),
            )
        alwaysUi.refreshColors()
        candidateUi.refreshColors()
        // the compact candidate rows live inside candidateUi and re-bind via the delegate
        candidate.refreshColors()
        tabUi.refreshColors()
    }

    override fun onStartInput(info: EditorInfo) {
        evalAlwaysUiState()
    }

    /**
     * Binds the bar to the page on screen. The host calls this after a page was
     * shown, so the bar no longer depends on broadcast event ordering.
     */
    fun bindPage(page: InputPage?) {
        // Whether the bar is shown at all is the host's decision; here only its
        // contents are bound, so both happen in the same layout pass.
        val spec = page?.takeIf { it.showsBar }?.barSpec()
        if (spec == null) {
            if (customKeyboardBar) {
                // 从菜单/剪贴板等页面退回来时，统一返回条要顶回去。
                showCustomKeyboardBar()
                return
            }
            barStateMachine.push(InputBarStateMachine.TransitionEvent.PageHidden)
            return
        }
        // Another page with a bar may have left its extra view behind; the
        // state machine only clears it when the bar leaves the tab state.
        tabUi.removeExternal()
        tabUi.setTitle(spec.title)
        tabUi.setBackButtonOnClickListener { navigator.back() }
        spec.external?.let { tabUi.addExternal(it, spec.showTitle) }
        barStateMachine.push(InputBarStateMachine.TransitionEvent.PageWithBarShown)
    }

    private val suggestionSize by lazy {
        Size(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(themedHeight))
    }

    private val directExecutor by lazy {
        Executor { it.run() }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleInlineSuggestions(response: InlineSuggestionsResponse): Boolean {
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            isInlineSuggestionPresent = false
            return true
        }
        var pinned: InlineSuggestion? = null
        val scrollable = mutableListOf<InlineSuggestion>()
        var extraPinnedCount = 0
        suggestions.forEach {
            if (it.info.isPinned) {
                if (pinned == null) {
                    pinned = it
                } else {
                    scrollable.add(extraPinnedCount++, it)
                }
            } else {
                scrollable.add(it)
            }
        }
        service.lifecycleScope.launch {
            alwaysUi.inlineSuggestionsUi.setPinnedView(
                pinned?.let { inflateInlineContentView(it) },
            )
        }
        service.lifecycleScope.launch {
            val views = scrollable.map { s ->
                service.lifecycleScope.async {
                    inflateInlineContentView(s)
                }
            }.awaitAll()
            alwaysUi.inlineSuggestionsUi.setScrollableViews(views)
        }
        isInlineSuggestionPresent = true
        evalAlwaysUiState()
        return true
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun inflateInlineContentView(suggestion: InlineSuggestion): InlineContentView? = suspendCancellableCoroutine { c ->
        // callback view might be null
        suggestion.inflate(context, suggestionSize, directExecutor) { v ->
            c.resume(v)
        }
    }

    /**
     * Seed the toolbar toggle buttons with the current value of their rime
     * options. Rime access stays here in the delegate: the buttons themselves
     * are pure views and only react to [updateButtonsStyle].
     */
    private fun syncToolbarOptionStates() {
        val options = alwaysUi.toggleOptions()
        if (options.isEmpty()) return
        rime.launchOnReady { api ->
            val states = options.associateWith { api.getRuntimeOption(it) }
            ContextCompat.getMainExecutor(context).execute {
                states.forEach { (option, enabled) ->
                    alwaysUi.updateButtonsStyle(option, enabled)
                }
            }
        }
    }

    override fun onRimeOptionUpdated(value: RimeMessage.OptionMessage.Data) {
        alwaysUi.updateButtonsStyle(value.option, value.value)
    }
}

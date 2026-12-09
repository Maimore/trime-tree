/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.page

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.updateLayoutParams
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.transition.Transition
import androidx.transition.TransitionManager
import androidx.transition.TransitionSet
import com.osfans.trime.R
import com.osfans.trime.ime.broadcast.InputBroadcaster
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import timber.log.Timber

/**
 * The single slot the board shows pages in.
 *
 * It owns the bar/content layout, the view cache, the transition and the
 * rollback when a page fails to show. It never decides where to go and does not
 * know any concrete page.
 */
class InputHost(override val di: DI) : DIAware {
    private companion object {
        /** 页切换统一 130ms：够看出是淡入，又不会拖到影响打字。 */
        const val PAGE_TRANSITION_MS = 130L
    }

    private val context: ContextThemeWrapper by instance()
    private val broadcaster: InputBroadcaster by instance()

    private val barSlot = context.frameLayout()
    private val contentSlot = context.frameLayout()

    val view: LinearLayout by lazy {
        LinearLayout(context).apply {
            id = R.id.input_host
            orientation = LinearLayout.VERTICAL
            add(
                barSlot,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            add(
                contentSlot,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
    }

    private val views = mutableMapOf<InputPage, View>()

    private var currentPage: InputPage? = null
    private var currentView: View? = null

    init {
        // 卡片尺寸变化时重算：页面换了宽高，逻辑尺寸也要跟着变。
        contentSlot.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (l != oldL || t != oldT || r != oldR || b != oldB) applyContentScale()
        }
    }

    private var totalHeightPx = 0
    private var contentHidden = false

    /**
     * 悬浮卡缩放系数（1f 停靠）。
     *
     * 页面里的字号/内边距都是建视图时按固定 dp 算死的，没法逐个改，
     * 所以这里用「先按 slot/scale 的逻辑尺寸排版，再整体缩回去」的办法：
     * 视觉上等价于把整块内容按 scale 打印在同样大的区域里。
     */
    private var contentScale = 1f

    /**
     * Whether the shared bar may be shown at all (the "hide input bar"
     * preference). The host decides the bar's visibility together with the
     * page's [InputPage.showsBar], before the page is laid out, so expanding a
     * page never animates an empty bar strip away.
     */
    var barEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            currentPage?.let { setBarVisible(barVisibleFor(it), animate = false) }
        }

    /** 悬浮卡缩放：整页内容等比缩，停在 1f 即恢复。 */
    fun setContentScale(scale: Float) {
        if (contentScale == scale) return
        contentScale = scale
        applyContentScale()
        currentPage?.onFloatingScaleChanged(scale)
    }

    private fun applyContentScale() {
        val width = contentSlot.width - contentSlot.paddingLeft - contentSlot.paddingRight
        val height = contentSlot.height - contentSlot.paddingTop - contentSlot.paddingBottom
        if (width <= 0 || height <= 0) return
        // 键盘页的按键本身已经按百分比缩过，不能再缩第二次。
        val scale = if (currentPage?.scalesWithFloatingCard == false) 1f else contentScale
        val children = contentSlot.childCount
        for (i in 0 until children) {
            val child = contentSlot.getChildAt(i)
            child.pivotX = 0f
            child.pivotY = 0f
            child.scaleX = scale
            child.scaleY = scale
            (child.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.width = (width / scale).toInt()
                it.height = (height / scale).toInt()
            }
        }
    }

    /** Called after the current page changed; set by the input view. */
    var onPageChanged: ((InputPage?) -> Unit)? = null

    /** The bar's own height; the slot animates to and from it. */
    private var barHeightPx = 0
    private var barAnimator: ValueAnimator? = null

    /** Places the shared bar in its slot. */
    fun setBar(
        view: View,
        heightPx: Int,
    ) {
        barSlot.removeAllViews()
        barHeightPx = heightPx
        barSlot.add(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx),
        )
    }

    /** The bar is scaled with the floating card; its slot must follow. */
    fun setBarHeight(px: Int) {
        barHeightPx = px
        val child = barSlot.getChildAt(0) ?: return
        child.updateLayoutParams<FrameLayout.LayoutParams> { height = px }
        if (barSlot.visibility == View.VISIBLE && barAnimator == null) {
            barSlot.updateLayoutParams<LinearLayout.LayoutParams> {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        }
    }

    /**
     * The height the page area occupies when the bar is visible, so that a page
     * without a bar can take the same space instead of shrinking the window.
     */
    fun setTotalHeight(px: Int) {
        totalHeightPx = px
        applyHeight()
    }

    /**
     * Shows or collapses the shared bar. A page without a bar must not leave an
     * empty strip above it: the content then takes the whole page area.
     */
    private fun setBarVisible(
        visible: Boolean,
        animate: Boolean = true,
    ) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (barSlot.visibility == target && barAnimator == null) return
        barAnimator?.cancel()
        barAnimator = null
        val child = barSlot.getChildAt(0)
        // 展开候选页会整条去掉输入栏：栏位高度一帧内归零，内容区就被顶上去一格，
        // 看着就是"跳一下"。这里把栏高做成 130ms 收放，页面淡入的同时内容区连续长高。
        if (!animate || child == null || barHeightPx <= 0 || !barSlot.isLaidOut) {
            barSlot.visibility = target
            child?.alpha = 1f
            barSlot.updateLayoutParams<LinearLayout.LayoutParams> {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            return
        }
        if (visible) {
            barSlot.visibility = View.VISIBLE
            barSlot.updateLayoutParams<LinearLayout.LayoutParams> { height = 0 }
            child.alpha = 0f
        }
        val from = if (visible) 0 else barSlot.height.coerceAtLeast(0)
        val to = if (visible) barHeightPx else 0
        val animator =
            ValueAnimator.ofInt(from, to).apply {
                duration = PAGE_TRANSITION_MS
                interpolator = FastOutSlowInInterpolator()
                addUpdateListener {
                    val h = it.animatedValue as Int
                    barSlot.updateLayoutParams<LinearLayout.LayoutParams> { height = h }
                    child.alpha = (h.toFloat() / barHeightPx).coerceIn(0f, 1f)
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        // AnimatorListenerAdapter 里回调参数是 Animator，写成 ValueAnimator 会
                        // "overrides nothing"；要判类型再 smart cast。
                        override fun onAnimationEnd(animation: Animator) {
                            barSlot.updateLayoutParams<LinearLayout.LayoutParams> {
                                height = ViewGroup.LayoutParams.WRAP_CONTENT
                            }
                            child.alpha = 1f
                            if (!visible) barSlot.visibility = View.GONE
                            if (animation is ValueAnimator && barAnimator === animation) {
                                barAnimator = null
                            }
                        }
                    },
                )
            }
        barAnimator = animator
        animator.start()
    }

    private fun barVisibleFor(page: InputPage): Boolean = barEnabled && page.showsBar

    /** Insets the page content; the bar keeps the full width. */
    fun setContentPadding(
        start: Int,
        end: Int,
    ) {
        contentSlot.setPadding(start, 0, end, 0)
    }

    /** Hides the page content but keeps the bar, as the collapsed floating card does. */
    fun setContentVisible(visible: Boolean) {
        if (contentHidden == !visible) return
        contentHidden = !visible
        contentSlot.visibility = if (visible) View.VISIBLE else View.GONE
        applyHeight()
    }

    private fun applyHeight() {
        view.updateLayoutParams<ViewGroup.LayoutParams> {
            height = if (contentHidden) ViewGroup.LayoutParams.WRAP_CONTENT else totalHeightPx
        }
    }

    /**
     * Shows [page]. The switch is a transaction: the new view is built and shown
     * before the old one is touched, so a page that fails leaves the previous
     * one on screen. Returns whether [page] is on screen afterwards.
     */
    fun show(page: InputPage): Boolean {
        if (page === currentPage) return true
        val newView = viewFor(page) ?: return false

        val oldPage = currentPage
        val oldView = currentView

        // The bar is part of the page's layout: a page without one takes the
        // bar's height as well. Applying that before the new view is measured
        // keeps the swap from animating an empty strip.
        val previousBar = barSlot.visibility == View.VISIBLE
        val barVisible = barVisibleFor(page)
        setBarVisible(barVisible)

        if (oldView != null) {
            // 栏位现在是动画收放的，内容区连续长高或变矮，
            // 所以"页面要不要栏"两种情况都可以照常交叉淡入。
            prepareAnimation(
                oldPage?.exitAnimation(page),
                page.enterAnimation(oldPage),
                oldView,
                newView,
            )
        }

        contentSlot.add(
            newView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        try {
            page.onShown()
        } catch (e: Exception) {
            Timber.e(e, "Failed to show $page, staying on $oldPage")
            contentSlot.removeView(newView)
            releaseView(page)
            broadcaster.removeReceiver(page)
            // Put the bar back the way the page that stayed needs it.
            setBarVisible(previousBar, animate = false)
            return false
        }

        if (oldPage != null) {
            try {
                oldPage.onHidden()
            } catch (e: Exception) {
                Timber.e(e, "Failed to hide $oldPage")
            }
            contentSlot.removeView(oldView)
            if (!oldPage.observesWhileHidden) {
                broadcaster.removeReceiver(oldPage)
            }
        }

        currentPage = page
        currentView = newView
        page.onFloatingScaleChanged(contentScale)
        // 新页是按 MATCH_PARENT 加进来的，这里立刻改成“逻辑尺寸 + 缩放”。
        applyContentScale()
        if (!page.observesWhileHidden) {
            broadcaster.addReceiver(page)
        }
        onPageChanged?.invoke(page)
        Timber.d("Show $page")
        return true
    }

    /** Drops the cached view of [page]; its instance may still be reused. */
    private fun releaseView(page: InputPage) {
        val view = views.remove(page) ?: return
        if (view === currentView) {
            contentSlot.removeView(view)
            currentView = null
            currentPage = null
        }
    }

    /** Releases the page and everything it holds. */
    fun dispose(page: InputPage) {
        if (page === currentPage) {
            // Disposing the page on screen skips the normal swap, so run the
            // hide hook here as well; pages cancel their work in it.
            try {
                page.onHidden()
            } catch (e: Exception) {
                Timber.e(e, "Failed to hide $page")
            }
            contentSlot.removeAllViews()
            currentPage = null
            currentView = null
            setBarVisible(false)
            onPageChanged?.invoke(null)
        }
        broadcaster.removeReceiver(page)
        views.remove(page)?.let { contentSlot.removeView(it) }
        try {
            page.onDispose()
        } catch (e: Exception) {
            Timber.e(e, "Failed to dispose $page")
        }
    }

    /**
     * Restyles every page that already has a view. A page without one is built
     * with the new scheme when it is first shown, so it is not touched here.
     */
    fun refreshColors() {
        views.keys.forEach { it.refreshColors() }
    }

    private fun viewFor(page: InputPage): View? {
        views[page]?.let { return it }
        val view =
            try {
                page.contentView()
            } catch (e: Exception) {
                Timber.e(e, "Failed to create the view of $page")
                return null
            }
        views[page] = view
        if (page.observesWhileHidden) {
            broadcaster.addReceiver(page)
        }
        return view
    }

    private fun prepareAnimation(
        exitAnimation: Transition?,
        enterAnimation: Transition?,
        remove: View,
        add: View,
    ) {
        enterAnimation?.addTarget(add)
        exitAnimation?.addTarget(remove)
        TransitionManager.beginDelayedTransition(
            view,
            TransitionSet().apply {
                enterAnimation?.let { addTransition(it) }
                exitAnimation?.let { addTransition(it) }
                // 进和出必须同速：一快一慢会让交叉淡入变成"先空一帧再出现"。
                duration = PAGE_TRANSITION_MS
                ordering = TransitionSet.ORDERING_TOGETHER
            },
        )
    }
}

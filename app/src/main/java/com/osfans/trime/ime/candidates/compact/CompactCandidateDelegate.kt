/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.compact

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.core.Candidates
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.core.InputView
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.recyclerview.recyclerView
import kotlin.math.max

class CompactCandidateDelegate(override val di: DI) :
    DIAware,
    InputBroadcastReceiver {
    private val context: ContextThemeWrapper by instance()
    private val rime: RimeConnection by instance()
    private val scope: ThemeScope by instance()
    private val inputView: InputView by instance()

    private val theme: Theme
        get() = scope.theme

    private var layoutMinWidth = 0
    private var layoutFlexGrow = 0f

    private var highlightedPosition = -1

    private var canExpand = false

    /**
     * 同一次组字里只要溢出过一次，展开钮就一直留着。
     *
     * 悬浮/停靠来回切时，卡片宽度和条目尺寸是一起变的，逐次按几何采样会在
     * "刚好全部放得下"的边界上跳来跳去，按钮就闪来闪去。
     * 组字结束（候选清空）时清零，短组字全程放得下就从头到尾不出现。
     */
    private var overflowedThisComposition = false

    /**
     * Whether some candidates are not laid out in the row, i.e. expanding would
     * show more. Only the unroll button reads it.
     */
    var onCanExpandChanged: ((Boolean) -> Unit)? = null

    /**
     * The last bulk the row was given. The expanded page seeds itself from it
     * instead of reaching into the adapter that the row's RecyclerView holds.
     */
    var latestBulk: Candidates.Bulk? = null
        private set

    /** Restyles the compact list after a scheme switch; visible rows re-bind. */

    // 悬浮缩放后重建行，让每个 item 按新系数重算字号与行高。
    fun applyFloatingScale() {
        adapter.notifyDataSetChanged()
        // 宽度和条目尺寸同时变了，等这一帧布局落定再按新几何重算一次。
        view.post { refreshCanExpand() }
    }

    fun refreshColors() {
        separatorDrawable.paint.color = scope.colors.candidateSeparatorColor
        adapter.notifyDataSetChanged()
    }

    val adapter by lazy {
        CompactCandidateViewAdapter(scope).apply {
            setOnItemClickListener { _, _, position ->
                rime.launchOnReady { it.selectCandidate(position, global = true) }
            }
            setOnItemLongClickListener { _, view, position ->
                inputView.showCandidateActionMenu(position, items[position].text, view, global = true)
                true
            }
        }
    }

    val layoutManager by lazy {
        object : LinearLayoutManager(context, RecyclerView.HORIZONTAL, false) {
            override fun canScrollHorizontally(): Boolean = true

            override fun canScrollVertically(): Boolean = false

            override fun onLayoutCompleted(state: RecyclerView.State?) {
                super.onLayoutCompleted(state)
                refreshCanExpand()
                scrollHighlightedIntoView()
            }
        }
    }

    /**
     * 展开钮的判据：初始停在左端，完全落在可视区外的候选即表示还有更多。
     * 同一次组字一旦溢出过，展开钮就保持到候选清空。
     */
    private fun refreshCanExpand() {
        // 还没量过尺寸时几何没有意义，等 onLayoutCompleted 再来。
        if (view.width <= 0 || view.height <= 0) return
        val overflow =
            adapter.itemCount > 0 &&
                (visibleCandidateCount() < adapter.itemCount || adapter.total > adapter.itemCount)
        if (overflow) overflowedThisComposition = true
        setCanExpand(adapter.itemCount > 0 && (overflow || overflowedThisComposition))
    }

    /** 完全落在可视区里的子项个数；横向溢出的、被裁掉的都不算。 */
    private fun visibleCandidateCount(): Int {
        val rv = view
        val left = rv.paddingLeft
        val top = rv.paddingTop
        val right = rv.width - rv.paddingRight
        val bottom = rv.height - rv.paddingBottom
        if (right <= left || bottom <= top) return 0
        var count = 0
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i) ?: continue
            if (child.left >= left &&
                child.right <= right &&
                child.top >= top &&
                child.bottom <= bottom
            ) {
                count++
            }
        }
        return count
    }

    /** 当前高亮项滑出可视区时，把它拉回可视区边缘。 */
    private fun scrollHighlightedIntoView() {
        if (highlightedPosition < 0) return
        val child = layoutManager.findViewByPosition(highlightedPosition) ?: run {
            view.scrollToPosition(highlightedPosition)
            return
        }
        val left = view.paddingLeft
        val right = view.width - view.paddingRight
        if (child.left < left || child.right > right) {
            view.scrollToPosition(highlightedPosition)
        }
    }

    private val separatorGapPx = context.dp(theme.style.candidateSeparatorGap)

    private val separatorDrawable by lazy {
        ShapeDrawable(RectShape()).apply {
            val spacing = theme.style.candidateSpacing
            val intrinsicSize = max(spacing, context.dp(spacing)).toInt()
            intrinsicWidth = intrinsicSize
            intrinsicHeight = intrinsicSize
            paint.color = scope.colors.candidateSeparatorColor
        }
    }

    val view by lazy {
        context.recyclerView(R.id.candidate_view) {
            itemAnimator = null
            isFocusable = false
            isFocusableInTouchMode = false
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                defaultFocusHighlightEnabled = false
            }
            adapter = this@CompactCandidateDelegate.adapter
            layoutManager = this@CompactCandidateDelegate.layoutManager
            addItemDecoration(HorizontalSeparatorDecoration(separatorDrawable, separatorGapPx))
        }
    }

    override fun onCandidateListUpdate(data: Candidates.Bulk) {
        latestBulk = data
        val (total, highlighted, candidates) = data
        highlightedPosition = highlighted

        // 横向滑动栏按自然宽度排列，不按最大列数拉伸，也不留二次布局。
        layoutMinWidth = 0
        layoutFlexGrow = 0f
        adapter.updateLayoutParams(layoutMinWidth, layoutFlexGrow)
        adapter.updateCandidates(candidates, total, highlighted)

        view.post { scrollHighlightedIntoView() }

        // An empty list may not trigger `FlexboxLayoutManager#onLayoutCompleted()`.
        if (candidates.isEmpty()) {
            overflowedThisComposition = false
            setCanExpand(false)
        }
    }

    private fun setCanExpand(value: Boolean) {
        if (canExpand == value) return
        canExpand = value
        onCanExpandChanged?.invoke(value)
    }

    /** 横向候选栏分隔线：只依赖 RecyclerView 布局参数，兼容 LinearLayoutManager。 */
    private class HorizontalSeparatorDecoration(
        private val drawable: Drawable,
        private val sideGapPx: Int,
    ) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(
            outRect: Rect,
            view: View,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) {
            val offset = sideGapPx * 2 + drawable.intrinsicWidth
            when (parent.layoutDirection) {
                View.LAYOUT_DIRECTION_RTL -> outRect.left = offset
                else -> outRect.right = offset
            }
        }

        override fun onDraw(
            c: Canvas,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) {
            val width = drawable.intrinsicWidth
            if (width <= 0) return
            val inset = parent.dp(8)
            for (i in 0 until parent.childCount) {
                val view = parent.getChildAt(i)
                val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
                val left: Int
                val right: Int
                if (parent.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                    right = view.left - (lp?.leftMargin ?: 0) - sideGapPx
                    left = right - width
                } else {
                    left = view.right + (lp?.rightMargin ?: 0) + sideGapPx
                    right = left + width
                }
                val top = view.top - (lp?.topMargin ?: 0)
                val bottom = view.bottom + (lp?.bottomMargin ?: 0)
                drawable.setBounds(left, top + inset, right, bottom - inset)
                drawable.draw(c)
            }
        }
    }
}

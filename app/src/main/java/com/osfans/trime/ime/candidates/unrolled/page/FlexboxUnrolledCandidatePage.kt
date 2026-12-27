/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.unrolled.page

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.AlignItems
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import com.osfans.trime.ime.candidates.CandidateItemUi
import com.osfans.trime.ime.candidates.CandidateListAdapter
import com.osfans.trime.ime.candidates.CandidateViewHolder
import com.osfans.trime.ime.candidates.unrolled.UnrolledCandidateLayout
import com.osfans.trime.ime.candidates.unrolled.decoration.FlexboxHorizontalDecoration
import com.osfans.trime.ime.core.FloatingUiScale
import org.kodein.di.DI
import splitties.dimensions.dp
import splitties.views.dsl.core.wrapContent
import kotlin.math.max

class FlexboxUnrolledCandidatePage(di: DI) : BaseUnrolledCandidatePage(di) {
    /**
     * 首行末项的 adapter position（-1 表示无）。
     * 只给这一项加右边距 = 折叠钮 40dp + 右侧缩进 8dp；其余项 marginEnd 恒为 0，
     * 这样首行给折叠钮让位，第二行起仍然铺满全宽。
     */
    private var reservedPosition = -1

    /** 用于在 bind 前量出候选自然宽度的探针，复用同一个视图。 */
    private var measureProbe: CandidateItemUi? = null

    /** 首行右侧要让出的宽度：折叠钮本身（网格右 padding 已让出钮右侧缩进）。 */
    private val reserveEndPx: Int
        get() = context.dp(UnrolledCandidateLayout.BUTTON_WIDTH_DP)

    /**
     * 按真实字体/注音/缩放量出每项的自然宽度，推算出「首行在给折叠钮留出
     * reserveEndPx 后能放下哪些项」。在布局前就把 margin 设对，避免布局完成后再改
     * margin 导致的二次 relayout 抖动，也避免用迭代猜末项造成左右跳。
     */
    private fun computeFirstRowLastPosition(rowWidth: Int): Int {
        if (rowWidth <= 0) return -1
        val count = adapter.itemCount
        if (count <= 0) return -1
        val rvPadding =
            if (isCandidateLayoutInitialized()) {
                candidateLayout.recyclerView.paddingLeft + candidateLayout.recyclerView.paddingRight
            } else {
                0
            }
        val available = rowWidth - rvPadding - reserveEndPx
        if (available <= 0) return 0
        val probe = measureProbe ?: CandidateItemUi(context, scope).also { measureProbe = it }
        val scale = FloatingUiScale.factor
        val minWidth = context.dp(40)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val heightSpec =
            View.MeasureSpec.makeMeasureSpec(
                context.dp((theme.style.candidateViewHeight * scale).toInt()),
                View.MeasureSpec.EXACTLY,
            )
        var used = 0
        var last = -1
        for (i in 0 until count) {
            val item = adapter.currentList.getOrNull(i) ?: break
            probe.update(item, false)
            probe.root.measure(widthSpec, heightSpec)
            val itemWidth = max(minWidth, probe.root.measuredWidth)
            if (last >= 0 && used + itemWidth > available) break
            used += itemWidth
            last = i
        }
        return last
    }

    /**
     * 布局前拿到网格的最终逻辑宽度。RecyclerView 首次 bind 时自身的 width 还是 0
     * （子项测量发生在 onMeasure 阶段，View.layout 还没回写 right-left），此时
     * Flexbox 仍按父容器给定宽度（InputHost 写入的 layoutParams.width，已含悬浮缩放）
     * 排版；拿不到再退回 parent 可用宽度，避免首帧用 0 宽度算错、第二帧才修正造成跳动。
     */
    private fun resolveRowWidth(): Int {
        if (!isCandidateLayoutInitialized()) return 0
        val layout = candidateLayout
        val fromLp = layout.layoutParams?.width ?: 0
        if (fromLp > 0) return fromLp
        val rvWidth = layout.recyclerView.width
        if (rvWidth > 0) return rvWidth
        val parent = layout.parent as? View
        if (parent != null) {
            val w = parent.width - parent.paddingLeft - parent.paddingRight
            if (w > 0) return w
        }
        return 0
    }

    private fun updateRowReserve(width: Int) {
        reservedPosition = computeFirstRowLastPosition(width)
    }

    /**
     * 兜底：首次 bind 时宽度可能还没拿到，等 RecyclerView 真正完成布局后校验一次；
     * 正常在 bind 时算对的话这里直接返回，不会产生额外布局。
     */
    private fun verifyFirstRowReserve() {
        if (!isCandidateLayoutInitialized()) return
        val rv = candidateLayout.recyclerView
        if (rv.width <= 0) return
        var firstRowTop: Int? = null
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            if (rv.getChildAdapterPosition(child) == 0) {
                firstRowTop = child.top
                break
            }
        }
        val rowTop = firstRowTop ?: return
        var actualLast = -1
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            if (child.top == rowTop) {
                val pos = rv.getChildAdapterPosition(child)
                if (pos > actualLast) actualLast = pos
            }
        }
        if (actualLast == reservedPosition) return
        val expected = computeFirstRowLastPosition(rv.width)
        if (expected == reservedPosition) return
        reservedPosition = expected
        var changed = false
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            val pos = rv.getChildAdapterPosition(child)
            val lp = child.layoutParams as? FlexboxLayoutManager.LayoutParams ?: continue
            val want = if (pos == expected) reserveEndPx else 0
            if (lp.marginEnd != want) {
                lp.marginEnd = want
                changed = true
            }
        }
        if (changed) rv.requestLayout()
    }

    override val adapter by lazy {
        object : CandidateListAdapter(scope) {
            override fun onCreateViewHolder(
                parent: ViewGroup,
                viewType: Int,
            ): CandidateViewHolder = super.onCreateViewHolder(parent, viewType).apply {
                itemView.apply {
                    minimumWidth = dp(40)
                    val itemHeight = dp(theme.style.run { candidateViewHeight + commentHeight })
                    layoutParams =
                        FlexboxLayoutManager
                            .LayoutParams(wrapContent, itemHeight)
                            .apply { flexGrow = 1f }
                }
            }

            override fun onBindViewHolder(
                holder: CandidateViewHolder,
                position: Int,
            ) {
                super.onBindViewHolder(holder, position)
                if (position == 0) {
                    updateRowReserve(resolveRowWidth())
                }
                val lp = holder.itemView.layoutParams as? FlexboxLayoutManager.LayoutParams
                if (lp != null) {
                    val want = if (position == reservedPosition) reserveEndPx else 0
                    if (lp.marginEnd != want) lp.marginEnd = want
                }
                bindCandidateUiViewHolder(holder)
            }
        }
    }

    override val layoutManager by lazy {
        object : FlexboxLayoutManager(context) {
            override fun onLayoutCompleted(state: RecyclerView.State?) {
                super.onLayoutCompleted(state)
                verifyFirstRowReserve()
            }
        }.apply {
            justifyContent = JustifyContent.SPACE_AROUND
            alignItems = AlignItems.FLEX_START
        }
    }

    override fun onCreateCandidateLayout(): UnrolledCandidateLayout = UnrolledCandidateLayout(context, scope).apply {
        recyclerView.apply {
            adapter = this@FlexboxUnrolledCandidatePage.adapter
            layoutManager = this@FlexboxUnrolledCandidatePage.layoutManager
            addItemDecoration(FlexboxHorizontalDecoration(separatorDrawable))
            addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(
                        recyclerView: RecyclerView,
                        dx: Int,
                        dy: Int,
                    ) {
                        updatePageControls()
                    }
                },
            )
        }
    }

    override fun updatePageControls() {
        if (!isCandidateLayoutInitialized()) return
        checkViewportPrefetch(layoutManager.findLastCompletelyVisibleItemPosition())
    }
}

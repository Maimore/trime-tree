/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.unrolled.page

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.AlignItems
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import com.osfans.trime.ime.candidates.CandidateViewHolder
import com.osfans.trime.ime.candidates.unrolled.PagingCandidateViewAdapter
import com.osfans.trime.ime.candidates.unrolled.UnrolledCandidateLayout
import com.osfans.trime.ime.candidates.unrolled.decoration.FlexboxHorizontalDecoration
import com.osfans.trime.ime.page.InputPage
import org.kodein.di.DI
import splitties.dimensions.dp
import splitties.views.dsl.core.wrapContent
import kotlin.math.abs

class FlexboxUnrolledCandidatePage(di: DI) : BaseUnrolledCandidatePage(di) {
    override val adapter by lazy {
        object : PagingCandidateViewAdapter(scope) {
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
                bindCandidateUiViewHolder(holder)
            }
        }
    }

    override val layoutManager by lazy {
        object : FlexboxLayoutManager(context) {
            override fun onLayoutCompleted(state: RecyclerView.State?) {
                super.onLayoutCompleted(state)
                reserveFoldButtonSpace()
            }
        }.apply {
            justifyContent = JustifyContent.SPACE_AROUND
            alignItems = AlignItems.FLEX_START
        }
    }

    /**
     * 展开页只剩右上角一个折叠钮，首行最后一项要给钮让出同样的宽度；
     * 其余行没有按钮，保持整行铺满。
     *
     * Flexbox 的 flexGrow 会让每行拉满容器宽度，所以给首行最后一项加右边距，
     * 该行剩余空间减少后自然整体收进钮的左侧。布局完成后检查一次，收敛即止。
     */
    private fun reserveFoldButtonSpace() {
        if (!::candidateLayout.isInitialized) return
        val rv = candidateLayout.recyclerView
        val width = rv.width
        if (width <= 0 || rv.childCount == 0) return
        val buttonWidth = context.dp(UnrolledCandidateLayout.BUTTON_WIDTH_DP)
        val targetRight = width - buttonWidth

        var firstTop = Int.MAX_VALUE
        for (i in 0 until rv.childCount) {
            val top = rv.getChildAt(i).top
            if (top < firstTop) firstTop = top
        }
        var lastIndex = -1
        var lastPos = -1
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            if (child.top != firstTop) continue
            val pos = rv.getChildAdapterPosition(child)
            if (pos > lastPos) {
                lastPos = pos
                lastIndex = i
            }
        }
        if (lastIndex < 0) return

        var needLayout = false
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            val lp = child.layoutParams as? FlexboxLayoutManager.LayoutParams ?: continue
            val current = lp.marginEnd
            val desired =
                if (i == lastIndex) {
                    val delta = child.right - targetRight
                    when {
                        abs(delta) <= 1 -> current
                        else -> (current + delta).coerceIn(0, buttonWidth)
                    }
                } else if (current != 0) {
                    0
                } else {
                    current
                }
            if (desired != current) {
                lp.marginEnd = desired
                needLayout = true
            }
        }
        if (needLayout) {
            rv.post { rv.requestLayout() }
        }
    }

    override fun onCreateCandidateLayout(): UnrolledCandidateLayout = UnrolledCandidateLayout(context, scope).apply {
        recyclerView.apply {
            adapter = this@FlexboxUnrolledCandidatePage.adapter
            layoutManager = this@FlexboxUnrolledCandidatePage.layoutManager
            addItemDecoration(FlexboxHorizontalDecoration(separatorDrawable))
        }
    }
}

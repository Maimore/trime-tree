/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.unrolled.page

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.AlignItems
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import com.osfans.trime.ime.candidates.CandidateListAdapter
import com.osfans.trime.ime.candidates.CandidateViewHolder
import com.osfans.trime.ime.candidates.unrolled.UnrolledCandidateLayout
import com.osfans.trime.ime.candidates.unrolled.decoration.FlexboxHorizontalDecoration
import org.kodein.di.DI
import splitties.dimensions.dp
import splitties.views.dsl.core.wrapContent

class FlexboxUnrolledCandidatePage(di: DI) : BaseUnrolledCandidatePage(di) {
    override val adapter by lazy {
        object : CandidateListAdapter(scope) {
            override fun onCreateViewHolder(
                parent: ViewGroup,
                viewType: Int,
            ): CandidateViewHolder =
                super.onCreateViewHolder(parent, viewType).apply {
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
        FlexboxLayoutManager(context).apply {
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

    /** 一屏整数行的像素高度：按整行翻页，翻完页首仍落在行边界上，不会留半行。 */
    private fun pageStep(): Int {
        if (!isCandidateLayoutInitialized()) return 0
        val rv = candidateLayout.recyclerView
        val row =
            rv.getChildAt(0)?.height?.takeIf { it > 0 }
                ?: context.dp(theme.style.run { candidateViewHeight + commentHeight })
        if (row <= 0) return 0
        val rows = (rv.height / row).coerceAtLeast(1)
        return rows * row
    }

    override fun prevPage() {
        if (!isCandidateLayoutInitialized()) return
        val rv = candidateLayout.recyclerView
        val step = pageStep()
        if (step <= 0 || !rv.canScrollVertically(-1)) return
        rv.smoothScrollBy(0, -step)
    }

    override fun nextPage() {
        if (!isCandidateLayoutInitialized()) return
        val rv = candidateLayout.recyclerView
        val step = pageStep()
        if (step <= 0) return
        if (!rv.canScrollVertically(1)) {
            if (canRetryAppend()) retryAppend()
            return
        }
        rv.smoothScrollBy(0, step)
    }

    override fun updatePageControls() {
        if (!isCandidateLayoutInitialized()) return
        val rv = candidateLayout.recyclerView
        candidateLayout.pageUpBtn.isEnabled = rv.canScrollVertically(-1)
        candidateLayout.pageDnBtn.isEnabled =
            rv.canScrollVertically(1) || canRetryAppend()
        checkViewportPrefetch(layoutManager.findLastCompletelyVisibleItemPosition())
    }
}

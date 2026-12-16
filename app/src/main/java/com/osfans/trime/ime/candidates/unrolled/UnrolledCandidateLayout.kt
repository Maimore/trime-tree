// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.candidates.unrolled

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.constraintlayout.widget.ConstraintLayout
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.ui.ToolButton
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.add
import splitties.views.dsl.recyclerview.recyclerView

/**
 * 展开后的候选网格。只留一个折叠钮：位置和候选栏上的展开钮相同（右上角、
 * 40dp 方块、在首行里垂直居中），图标换成向上的尖头。
 *
 * 网格本身始终占满全宽，保证除首行之外的每一行都能铺满；折叠钮浮在右上角，
 * 由 FlexboxUnrolledCandidatePage 只给首行末项加 44dp 右边距（40dp 钮 + 4dp 缩进）
 * 留出占位。这样不会像把 RecyclerView 整体缩窄那样让所有行右侧空出一列、整页左偏。
 */
@SuppressLint("ViewConstructor")
class UnrolledCandidateLayout(
    context: Context,
    private val scope: ThemeScope,
) : ConstraintLayout(context) {
    private val theme: Theme
        get() = scope.theme

    val recyclerView =
        recyclerView {
            // 网格和折叠钮都要在测量前有 id。
            id = View.generateViewId()
            isVerticalScrollBarEnabled = false
        }

    val backButton = stripButton(R.drawable.ic_baseline_expand_less_24, R.string.candidates_collapse)

    private val buttons = listOf(backButton)

    init {
        id = R.id.unrolled_candidate_view
        background = pageBackground()

        add(
            recyclerView,
            lParams {
                topOfParent()
                bottomOfParent()
                startOfParent()
                endOfParent()
            },
        )
        val buttonSize = dp(BUTTON_WIDTH_DP)
        val barHeight = dp(theme.style.run { candidateViewHeight + commentHeight })
        val sidePad = dp(SIDE_PADDING_DP)
        add(
            backButton,
            lParams(buttonSize, buttonSize) {
                topOfParent()
                endOfParent()
                marginEnd = sidePad
                topMargin = ((barHeight - buttonSize) / 2).coerceAtLeast(0)
            },
        )
    }

    /** Restyles the container and its action after a scheme switch. */
    fun refreshColors() {
        background = pageBackground()
        buttons.forEach { it.refreshColors() }
    }

    private fun pageBackground() = scope.decorDrawable(
        "candidate_background",
        "candidate_border_color",
        dp(theme.style.candidateBorder),
        dp(theme.style.candidateBorderRound),
    )

    private fun stripButton(
        @DrawableRes icon: Int,
        @StringRes description: Int,
    ) = ToolButton(context, icon, scope).apply {
        id = generateViewId()
        contentDescription = context.getString(description)
    }

    companion object {
        /** 折叠钮边长，与候选栏展开钮（CandidateUi.UNROLL_BUTTON_DP）一致。 */
        const val BUTTON_WIDTH_DP = 40
        /** 折叠钮距右边缘的缩进（dp），与候选栏展开钮保持同一值。 */
        const val SIDE_PADDING_DP = 4
    }
}
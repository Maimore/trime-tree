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
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.topToBottomOf
import splitties.views.dsl.constraintlayout.bottomToTopOf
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
 * 网格本身始终占满全宽，保证除首行之外的每一行都能铺满；网格自身左右各留 4dp padding，
 * 与候选栏两端缩进对齐。折叠钮浮在右上角（距右边缘 4dp、宽 40dp），
 * 由 FlexboxUnrolledCandidatePage 只给首行末项加 40dp 右边距留出钮的位置（网格右 padding
 * 的 4dp 已经让出了钮右侧的缩进）。这样不会像把 RecyclerView 整体缩窄那样让所有行
 * 右侧空出一列、整页左偏。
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

    val backButton = stripButton(R.drawable.ic_sym_arrow_back_24, R.string.candidates_collapse)

    private val buttons = listOf(backButton)

    private val strip = constraintLayout {
        id = View.generateViewId()
        buttons.forEachIndexed { index, button ->
            add(
                button,
                lParams {
                    matchConstraintPercentWidth = 1f
                    startOfParent()
                    endOfParent()
                    if (index == 0) topOfParent() else topToBottomOf(buttons[index - 1])
                    if (index == buttons.lastIndex) bottomOfParent() else bottomToTopOf(buttons[index + 1])
                    verticalWeight = 1f
                },
            )
        }
    }

    init {
        id = R.id.unrolled_candidate_view
        background = pageBackground()
        val sidePad = dp(SIDE_PADDING_DP)
        recyclerView.setPadding(sidePad, 0, sidePad, 0)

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
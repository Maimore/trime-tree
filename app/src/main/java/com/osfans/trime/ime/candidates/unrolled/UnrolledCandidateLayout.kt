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
import kotlin.math.max

/**
 * 展开后的候选网格，右侧一列四个动作：返回、退格、上一页、下一页。
 *
 * 这一列宽度和候选栏的展开钮一致（40dp、距右边缘 4dp），网格把它整列让出去，
 * 所以按钮任何时候都不会压在候选上，滚动也一样。返回钮在首行内垂直居中，
 * 与候选栏展开钮同心，展开/收起的瞬间按钮不跳；其余三个依次落在后面的候选行中心。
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
            // 网格和按钮列都要在测量前有 id。
            id = View.generateViewId()
            isVerticalScrollBarEnabled = false
        }

    val backButton = stripButton(R.drawable.ic_sym_arrow_back_24, R.string.candidates_collapse)

    val backspaceButton =
        stripButton(R.drawable.ic_outline_backspace_24, R.string.candidates_backspace).apply {
            // 按住连续删除，和按住键盘上的退格一致。
            isRepeatable = true
        }

    val pageUpBtn = stripButton(R.drawable.ic_sym_expand_less_24, R.string.candidates_page_up)
    val pageDnBtn = stripButton(R.drawable.ic_sym_expand_more_24, R.string.candidates_page_down)

    private val buttons = listOf(backButton, backspaceButton, pageUpBtn, pageDnBtn)

    init {
        id = R.id.unrolled_candidate_view
        background = pageBackground()
        val sidePad = dp(SIDE_PADDING_DP)
        val buttonSize = dp(BUTTON_WIDTH_DP)
        // 右侧把整列按钮让出去，网格每行宽度一致，不再需要单独给首行留位。
        recyclerView.setPadding(sidePad, 0, sidePad + buttonSize, 0)

        add(
            recyclerView,
            lParams {
                topOfParent()
                bottomOfParent()
                startOfParent()
                endOfParent()
            },
        )

        val rowHeight = dp(theme.style.run { candidateViewHeight + commentHeight })
        val lead = ((rowHeight - buttonSize) / 2).coerceAtLeast(0)
        val step = max(rowHeight, buttonSize + dp(BUTTON_GAP_DP))
        buttons.forEachIndexed { index, button ->
            add(
                button,
                lParams(buttonSize, buttonSize) {
                    topOfParent()
                    endOfParent()
                    marginEnd = sidePad
                    topMargin = lead + index * step
                },
            )
        }
    }

    /** Restyles the container and its actions after a scheme switch. */
    fun refreshColors() {
        background = pageBackground()
        buttons.forEach { it.refreshColors() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 面板矮到放不下四行时压缩按钮间距，保证最后一个按钮不出界。
        val buttonSize = dp(BUTTON_WIDTH_DP)
        val rowHeight = dp(theme.style.run { candidateViewHeight + commentHeight })
        val lead = ((rowHeight - buttonSize) / 2).coerceAtLeast(0)
        var step = max(rowHeight, buttonSize + dp(BUTTON_GAP_DP))
        if (h > 0) {
            val fitStep = (h - buttonSize - lead) / (buttons.size - 1)
            if (fitStep in 1 until step) step = fitStep
        }
        buttons.forEachIndexed { index, button ->
            val lp = button.layoutParams as ConstraintLayout.LayoutParams
            val want = lead + index * step
            if (lp.topMargin != want) {
                lp.topMargin = want
                button.requestLayout()
            }
        }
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
        setIconSize(ICON_DP)
    }

    companion object {
        /** 按钮列宽度，与候选栏展开钮（CandidateUi.UNROLL_BUTTON_DP）一致。 */
        const val BUTTON_WIDTH_DP = 40
        /** 按钮列距右边缘的缩进（dp），与候选栏展开钮保持同一值。 */
        const val SIDE_PADDING_DP = 4
        /** 图标本体边长：主题里 24dp 显得偏大，取 22dp。 */
        private const val ICON_DP = 22
        /** 相邻按钮之间让出的额外空隙（dp），让四钮不那么挤。 */
        private const val BUTTON_GAP_DP = 20
    }
}

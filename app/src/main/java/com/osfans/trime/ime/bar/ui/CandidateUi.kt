/*
 * SPDX-FileCopyrightText: 2024 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar.ui

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.endToStartOf
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.matchConstraints
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.matchParent

class CandidateUi(
    override val ctx: Context,
    private val scope: ThemeScope,
    private val candidateRow: RecyclerView,
) : Ui {
    private val theme: Theme get() = scope.theme

    val unrollButton =
        ToolButton(ctx, R.drawable.ic_baseline_expand_more_24, scope).apply {
            visibility = View.INVISIBLE
        }

    private var uiScale = 1f

    override val root =
        ctx.constraintLayout {
            setPadding(0, 0, ctx.dp(SIDE_PADDING_DP), 0)
            add(
                candidateRow,
                lParams(matchConstraints, matchParent) {
                    centerVertically()
                    startOfParent(dp(theme.style.candidatePadding / 2))
                    endToStartOf(unrollButton)
                },
            )
            add(
                unrollButton,
                lParams(dp(UNROLL_BUTTON_DP)) {
                    centerVertically()
                    endOfParent()
                },
            )
        }

    /** 悬浮卡缩放：展开钮的尺寸与右侧缩进按同一比例缩。 */
    fun applyFloatingScale(scale: Float) {
        if (uiScale == scale) return
        uiScale = scale
        root.setPadding(0, 0, ctx.dp(SIDE_PADDING_DP * scale).toInt(), 0)
        unrollButton.applyFloatingScale(scale)
        unrollButton.layoutParams = unrollButton.layoutParams.apply {
            width = ctx.dp((UNROLL_BUTTON_DP * scale).toInt())
            height = ctx.dp((UNROLL_BUTTON_DP * scale).toInt())
        }
        root.requestLayout()
    }

    /** Restyles the candidate bar after a scheme switch. */
    fun refreshColors() {
        unrollButton.refreshColors()
    }

    private companion object {
        const val UNROLL_BUTTON_DP = 40
        /** 候选栏右侧缩进（dp），展开钮距屏幕边缘。 */
        const val SIDE_PADDING_DP = 4
    }
}

// SPDX-FileCopyrightText: 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.bar.ui

import android.content.Context
import android.view.View
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.before
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.matchParent

class CandidateUi(
    override val ctx: Context,
    private val scope: ThemeScope,
    private val compatView: View,
) : Ui {
    val unrollButton =
        ToolButton(ctx, R.drawable.ic_baseline_expand_more_24, scope).apply {
            visibility = View.INVISIBLE
        }

    override val root =
        ctx.constraintLayout {
            val leftPad = ctx.dp(LEFT_PADDING_DP)
            val sidePad = ctx.dp(SIDE_PADDING_DP)
            setPadding(leftPad, 0, sidePad, 0)
            add(
                unrollButton,
                lParams(dp(UNROLL_BUTTON_DP)) {
                    centerVertically()
                    endOfParent()
                },
            )
            add(
                compatView,
                lParams(0, matchParent) {
                    centerVertically()
                    startOfParent(0)
                    before(unrollButton)
                },
            )
        }

    private var uiScale = 1f

    /** 悬浮卡缩放：展开钮的尺寸也按比例缩。 */
    fun applyFloatingScale(scale: Float) {
        if (uiScale == scale) return
        uiScale = scale
        val leftPad = (ctx.dp(LEFT_PADDING_DP) * scale).toInt()
        val sidePad = (ctx.dp(SIDE_PADDING_DP) * scale).toInt()
        root.setPadding(leftPad, 0, sidePad, 0)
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
        /** 候选栏左侧缩进（dp），避免首项胶囊圆角贴边框。 */
        const val LEFT_PADDING_DP = 2
        /** 候选栏右侧缩进（dp），展开钮距屏幕边缘。 */
        const val SIDE_PADDING_DP = 4
    }
}

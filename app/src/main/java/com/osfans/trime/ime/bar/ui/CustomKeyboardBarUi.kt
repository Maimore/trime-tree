/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar.ui

import android.content.Context
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add

/**
 * 进自定义键盘后的“统一返回条”：左边返回，右边折叠键盘，中间留空。
 *
 * 单独一条 bar，不借 Tab 行的 external 槽，避免和菜单页/剪贴板页的标题、扩展按钮互相覆盖。
 */
class CustomKeyboardBarUi(
    override val ctx: Context,
    private val scope: ThemeScope,
    onBack: () -> Unit,
    onHide: () -> Unit,
) : Ui {
    private val theme: Theme get() = scope.theme

    private val baseSize = theme.style.run { candidateViewHeight + commentHeight }
    private var uiScale = 1f

    private fun size(): Int = ctx.dp((baseSize * uiScale).toInt())

    private val backButton: ToolButton = run {
        val firstButtonConfig = theme.toolBar.buttons.firstOrNull()
        val backButtonConfig = firstButtonConfig?.copy(
            foreground = firstButtonConfig.foreground.copy(style = theme.toolBar.backStyle),
        )
        if (backButtonConfig != null) {
            ToolButton(ctx, backButtonConfig, scope)
        } else {
            ToolButton(ctx, R.drawable.ic_baseline_arrow_back_24, scope)
        }
    }.apply {
        setOnClickListener { onBack() }
    }

    private val hideButton = ToolButton(ctx, R.drawable.ic_baseline_arrow_drop_down_24, scope).apply {
        setOnClickListener { onHide() }
    }

    override val root = ctx.constraintLayout {
        add(
            backButton,
            lParams(size(), size()) {
                startOfParent()
                centerVertically()
            },
        )
        add(
            hideButton,
            lParams(size(), size()) {
                endOfParent()
                centerVertically()
            },
        )
    }

    // 悬浮卡缩放：返回箭头和折叠钮跟着一起缩。
    fun applyFloatingScale(scale: Float) {
        if (uiScale == scale) return
        uiScale = scale
        backButton.applyFloatingScale(scale)
        hideButton.applyFloatingScale(scale)
        val size = size()
        listOf(backButton, hideButton).forEach {
            (it.layoutParams as? androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)?.let { lp ->
                lp.width = size
                lp.height = size
            }
        }
        root.requestLayout()
    }
}

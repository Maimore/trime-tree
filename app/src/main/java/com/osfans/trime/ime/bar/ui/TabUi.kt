/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar.ui

import android.content.Context
import android.graphics.Typeface
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.after
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.matchConstraints
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.wrapContent
import splitties.views.gravityVerticalCenter

class TabUi(
    override val ctx: Context,
    private val scope: ThemeScope,
) : Ui {
    private val theme: Theme get() = scope.theme

    private val backButton: ToolButton

    init {
        val firstButtonConfig = theme.toolBar.buttons.firstOrNull()
        val backButtonConfig = firstButtonConfig?.copy(
            foreground = firstButtonConfig.foreground.copy(
                style = theme.toolBar.backStyle,
            ),
        )
        backButton = if (backButtonConfig != null) {
            ToolButton(ctx, backButtonConfig, scope)
        } else {
            ToolButton(ctx, R.drawable.ic_baseline_arrow_back_24, scope)
        }
    }

    private val titleText = textView {
        typeface = Typeface.defaultFromStyle(Typeface.BOLD)
        gravity = gravityVerticalCenter
        textSize = theme.style.candidateTextSize
        setTextColor(scope.colors.keyTextColor)
    }

    private var external: View? = null
    private var externalHasTitle = false

    private var uiScale = 1f

    private val baseSize = theme.style.run { candidateViewHeight + commentHeight }

    private val size: Int get() = ctx.dp((baseSize * uiScale).toInt())

    /**
     * 根布局不再统一加左右 padding，而是只给需要内缩的控件加 margin：
     * 这样液体键盘的 Tab 行（showTitle = false 的 external）可以真正通栏，
     * 由它自己的 RecyclerView 负责左右 4dp padding + clipToPadding=false，
     * 滚动时 Tab 能一直滑到屏幕边缘，而不是在距屏幕 8dp 的容器边界被硬裁。
     * 返回钮、设置钮等页面栏元素仍保持 8dp 缩进。
     */
    override val root =
        constraintLayout {
            val sidePad = ctx.dp(SIDE_PADDING_DP)
            add(
                backButton,
                lParams(size, size) {
                    startOfParent()
                    centerVertically()
                    marginStart = sidePad
                },
            )
            add(
                titleText,
                lParams(wrapContent, size) {
                    after(backButton, dp(8))
                    centerVertically()
                },
            )
        }

    /** 悬浮卡缩放：返回钮、标题字号跟着一起缩。 */
    fun applyFloatingScale(scale: Float) {
        if (uiScale == scale) return
        uiScale = scale
        backButton.applyFloatingScale(scale)
        titleText.textSize = theme.style.candidateTextSize * scale
        updateSize()
    }

    private fun updateSize() {
        val sidePad = (ctx.dp(SIDE_PADDING_DP) * uiScale).toInt()
        val size = size
        (backButton.layoutParams as? ConstraintLayout.LayoutParams)?.let {
            it.width = size
            it.height = size
            it.marginStart = sidePad
        }
        (titleText.layoutParams as? ConstraintLayout.LayoutParams)?.let {
            it.height = size
        }
        external?.let { view ->
            (view.layoutParams as? ConstraintLayout.LayoutParams)?.let { lp ->
                lp.height = size
                if (externalHasTitle) lp.marginEnd = sidePad
            }
        }
        root.requestLayout()
    }

    fun setBackButtonOnClickListener(block: () -> Unit) {
        backButton.setOnClickListener {
            block()
        }
    }

    fun setTitle(title: String) {
        titleText.text = title
    }

    fun addExternal(
        view: View,
        showTitle: Boolean,
    ) {
        if (external != null) {
            throw IllegalStateException("TabBar external view is already present")
        }
        backButton.isVisible = showTitle
        titleText.isVisible = showTitle
        external = view
        externalHasTitle = showTitle
        root.run {
            add(
                view,
                lParams(matchConstraints, size) {
                    centerVertically()
                    if (showTitle) {
                        after(titleText, dp(8))
                        endOfParent()
                        marginEnd = (ctx.dp(SIDE_PADDING_DP) * uiScale).toInt()
                    } else {
                        // 通栏：根布局没有 padding，液体键盘 Tab 行从这里拿到整屏宽度。
                        centerHorizontally()
                    }
                },
            )
        }
    }

    fun removeExternal() {
        external?.let {
            root.removeView(it)
            external = null
            externalHasTitle = false
        }
    }

    /** Restyles the tab bar after a scheme switch. */
    fun refreshColors() {
        backButton.refreshColors()
        titleText.setTextColor(scope.colors.keyTextColor)
    }

    private companion object {
        /** 页面栏元素（返回钮、设置钮等）左右两端缩进（dp）。 */
        const val SIDE_PADDING_DP = 8
    }
}
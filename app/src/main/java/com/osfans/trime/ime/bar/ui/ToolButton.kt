/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.shapes.OvalShape
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.data.theme.model.ToolBar
import com.osfans.trime.ime.core.AutoScaleTextView
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.ime.keyboard.KeyboardPage
import com.osfans.trime.util.styledFloat
import splitties.dimensions.dp
import splitties.views.dsl.core.add
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.view
import splitties.views.gravityCenter
import splitties.views.imageDrawable
import splitties.views.imageResource
import splitties.views.padding
import kotlin.math.roundToInt

open class ToolButton(context: Context, private val scope: ThemeScope) : GestureFrame(context) {

    private val image = imageView {
        isClickable = false
        isFocusable = false
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.CENTER_INSIDE
    }

    private val label = view(::AutoScaleTextView) {
        isClickable = false
        isFocusable = false
        isSingleLine = true
        includeFontPadding = false
        gravity = gravityCenter
        scaleMode = AutoScaleTextView.Mode.Horizontal
    }

    fun setIconScale(scalePercent: Int) {
        val scale = scalePercent.coerceIn(20, 300) / 100f
        val padding = (basePadding * scale).roundToInt()
        val drawable = image.drawable
        val iconWidth = drawable?.intrinsicWidth?.takeIf { it > 0 } ?: dp(24)
        val iconHeight = drawable?.intrinsicHeight?.takeIf { it > 0 } ?: dp(24)
        image.setPadding(padding, padding, padding, padding)
        image.updateLayoutParams {
            width = (iconWidth * scale).roundToInt() + padding * 2
            height = (iconHeight * scale).roundToInt() + padding * 2
        }
    }

    /** 图标本体的固定边长（dp，不含内边距），用来把纯图标按钮画小一点。 */
    fun setIconSize(sizeDp: Int) {
        image.setPadding(0, 0, 0, 0)
        image.updateLayoutParams {
            width = dp(sizeDp)
            height = dp(sizeDp)
        }
    }

    var option: String? = null
        private set
    private var optionEnabled = false
        set(value) {
            if (field == value) return
            field = value
            updateContent()
        }

    private var optionStyles: List<String> = listOf()
    private var singleStyle = ""

    private var actionLabel = ""
    private var config: ToolBar.Button? = null
    private var styleOn = ""
    private var floatingButton = false

    private var fontSize = 0f
    private var basePadding = 0
    private var uiScale = 1f
    private var colorStateList: ColorStateList? = null

    constructor(
        context: Context,
        @DrawableRes icon: Int,
        scope: ThemeScope,
    ) : this(context, scope) {
        applyIconTint()
        basePadding = dp(4)
        image.padding = basePadding
        setIcon(icon)
    }

    constructor(
        context: Context,
        config: ToolBar.Button,
        scope: ThemeScope,
    ) : this(context, scope) {
        this.config = config
        val keyAction = scope.theme.resolveAction(config.action)
        isRepeatable = keyAction.isRepeatable

        val fg = config.foreground
        val toggle = keyAction.toggle
        if (toggle.isNotEmpty() && config.foreground.optionStyles.size == 2) {
            option = toggle
            optionStyles = fg.optionStyles
        } else {
            singleStyle = fg.style
        }
        actionLabel = keyAction.getLabel(KeyboardPage.currentKeyboard)

        styleOn = fg.styleOn
        floatingButton = keyAction.command == "floating_keyboard"

        basePadding = dp(fg.padding)
        image.padding = basePadding
        label.padding = basePadding

        fontSize = fg.fontSize
        label.textSize = fontSize

        label.typeface = scope.theme.fonts.toolbar

        applyConfigColors(config)
    }

    /** Applies the tint of icon-only buttons; re-run on scheme switches. */
    private fun applyIconTint() {
        image.imageTintList =
            ColorStateList.valueOf(scope.colors.candidateTextColor)
    }

    /** Applies scheme-dependent colors; re-run on scheme switches. */
    private fun applyConfigColors(config: ToolBar.Button) {
        val fg = config.foreground
        colorStateList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(
                scope.color(fg.highlight.ifEmpty { "hilited_candidate_text_color" }),
                scope.color(fg.normal.ifEmpty { "candidate_text_color" }),
            ),
        )
        label.setTextColor(colorStateList)
        updateContent()

        val bg = config.background
        background = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                backgroundStateDrawable(bg, highlight = true),
            )
            addState(
                intArrayOf(),
                backgroundStateDrawable(bg, highlight = false),
            )
        }
    }

    /** 悬浮/停靠切换时换用 style_on；其他按钮调用无副作用。 */
    fun setFloatingActive(active: Boolean) {
        if (!floatingButton || option != null || styleOn.isEmpty()) return
        val next = if (active) styleOn else config?.foreground?.style.orEmpty()
        if (next == singleStyle) return
        singleStyle = next
        updateContent()
    }

    /**
     * 悬浮卡缩放：图标、文字、内边距一起按同一比例缩。
     * 之前只缩了外框尺寸，label 是 Horizontal 自动挤压模式，所以字形被横向压扁、ic@ 不变。
     */
    fun applyFloatingScale(scale: Float) {
        if (uiScale == scale) return
        uiScale = scale
        val padding = (basePadding * scale).toInt()
        image.padding = padding
        label.padding = padding
        label.textSize = fontSize * scale
        updateContent()
    }

    /** 临时换图标样式（统一返回按钮用），传 null 恢复主题里的 style。 */
    fun setStyleOverride(style: String?) {
        val next = style ?: config?.foreground?.style.orEmpty()
        if (option != null || next == singleStyle) return
        singleStyle = next
        updateContent()
    }

    /** Restyles this button after a scheme switch. */
    fun refreshColors() {
        val cfg = config
        if (cfg == null) {
            applyIconTint()
        } else {
            applyConfigColors(cfg)
        }
    }

    init {
        add(
            label,
            lParams {
                gravity = gravityCenter
            },
        )
        add(
            image,
            lParams {
                gravity = gravityCenter
            },
        )
    }

    fun setIcon(@DrawableRes src: Int) {
        image.imageResource = src
        label.isVisible = false
        image.isVisible = true
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else styledFloat(android.R.attr.disabledAlpha)
    }

    fun updateStyle(option: String, enabled: Boolean) {
        if (option == this.option) {
            optionEnabled = enabled
        }
    }

    private fun backgroundStateDrawable(bg: ToolBar.Button.Background, highlight: Boolean): Drawable {
        val color = if (highlight) {
            scope.color(bg.highlight.ifEmpty { "hilited_candidate_button_color" })
        } else {
            bg.normal.takeIf { it.isNotEmpty() }?.let(scope::color) ?: 0
        }
        return when (bg.type) {
            ToolBar.Button.Background.Type.RECTANGLE -> GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(bg.cornerRadius)
            }

            ToolBar.Button.Background.Type.CIRCLE -> ShapeDrawable(OvalShape()).apply { paint.color = color }
        }.let {
            val vInset = dp(bg.verticalInset)
            val hInset = dp(bg.horizontalInset)
            LayerDrawable(arrayOf(it)).apply {
                setLayerInset(0, hInset, vInset, hInset, vInset)
            }
        }
    }

    private fun updateContent() {
        // 用图标资源建的按钮（展开钮、菜单页齿轮等）没有 config，也就没有 style；
        // 这里再走一遍会把 setIcon 放进去的图标清掉、换成一个空 label，
        // 于是缩放一次（悬浮↔停靠来回切）图标就"消失"了。
        if (config == null) return

        val style = if (option != null && optionStyles.size == 2) {
            optionStyles[if (optionEnabled) 1 else 0]
        } else {
            singleStyle
        }

        // drawable: local image or iconics
        var useLocalImage = false
        val drawable = if (IMAGE_PATTERN.matches(style)) {
            useLocalImage = true
            scope.drawable(style)
        } else if (style.startsWith("ic@")) {
            val icon = "cmd_${style.substring(3)}"
            IconicsDrawable(context, icon).apply {
                sizeDp = (fontSize * uiScale).toInt()
            }
        } else {
            null
        }

        if (drawable != null) { // image icon
            image.imageDrawable = drawable
            image.imageTintList = if (!useLocalImage) colorStateList else null
            label.isVisible = false
            image.isVisible = true
        } else { // text icon
            label.text = if (useLocalImage || style.isEmpty()) actionLabel else style
            image.isVisible = false
            label.isVisible = true
        }
    }

    companion object {
        private val IMAGE_PATTERN = ".*\\.(png|jpg|gif|webp)$".toRegex()
    }
}

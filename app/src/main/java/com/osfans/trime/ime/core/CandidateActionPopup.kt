/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.osfans.trime.util.roundedRippleDrawable

/**
 * 候选长按菜单：顶部是单字的只读信息（五笔/拼音），下面是各项操作。
 * 用自定义 PopupWindow 而不是 PopupMenu，因为后者的标题固定单行，信息行放不下。
 */
class CandidateActionPopup(
    private val context: Context,
    private val anchor: View,
    private val info: List<Pair<Int, String>>,
    private val actions: List<Action>,
    /** 信息行跟随候选注释字体，字根里那些部首补充区字符才不会缺字。 */
    private val infoTypeface: Typeface,
) {
    class Action(
        val labelRes: Int,
        val iconRes: Int,
        val onClick: () -> Unit,
    )

    private val density = context.resources.displayMetrics.density

    private fun dp(value: Int) = (value * density).toInt()

    private val primaryColor = attrColor(android.R.attr.textColorPrimary, Color.BLACK)
    private val secondaryColor = attrColor(android.R.attr.textColorSecondary, Color.GRAY)
    private val surfaceColor = attrColor(
        android.R.attr.colorBackgroundFloating,
        attrColor(android.R.attr.colorBackground, Color.WHITE),
    )
    private val dividerColor = Color.argb(
        0x1F,
        Color.red(primaryColor),
        Color.green(primaryColor),
        Color.blue(primaryColor),
    )

    private fun attrColor(attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true)) return fallback
        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return tv.data
        }
        val resId = tv.resourceId
        if (resId == 0) return fallback
        return ContextCompat.getColorStateList(context, resId)?.defaultColor ?: fallback
    }

    private var popup: PopupWindow? = null

    fun dismiss() {
        popup?.dismiss()
        popup = null
    }

    fun show() {
        val content = buildContent()
        content.minimumWidth = dp(MIN_WIDTH_DP)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        content.measure(unspecified, unspecified)
        val width = content.measuredWidth.coerceAtMost(dp(MAX_WIDTH_DP))
        if (content.measuredWidth > width) {
            content.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
        }
        val window = PopupWindow(
            content,
            width,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            isFocusable = true
            setOnDismissListener { popup = null }
        }
        val height = content.measuredHeight
        // 候选栏贴着键盘上方，默认往上弹；上方放不下才往下。
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        val offsetY =
            if (location[1] >= height + dp(4)) -(height + anchor.height) else anchor.height
        window.showAsDropDown(anchor, 0, offsetY)
        popup = window
    }

    /** 外层留出 [SHADOW_PAD_DP]，否则 PopupWindow 会把卡片阴影裁掉。 */
    private fun buildContent(): FrameLayout = FrameLayout(context).apply {
        setPadding(dp(SHADOW_PAD_DP), dp(SHADOW_PAD_DP), dp(SHADOW_PAD_DP), dp(SHADOW_PAD_DP))
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(CORNER_DP).toFloat()
                    setColor(surfaceColor)
                }
                elevation = dp(ELEVATION_DP).toFloat()
                setPadding(0, dp(6), 0, dp(6))
                actions.forEach { addView(actionRow(it)) }
                if (info.isNotEmpty()) {
                    addView(divider(dp(5)))
                    info.forEach { (labelRes, value) ->
                        addView(infoRow(context.getString(labelRes), value))
                    }
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            },
        )
    }

    private fun infoRow(label: String, value: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(16), dp(4), dp(16), dp(4))
        addView(
            TextView(context).apply {
                text = label
                typeface = infoTypeface
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(secondaryColor)
                setPadding(0, dp(2), 0, 0)
                layoutParams = LinearLayout.LayoutParams(dp(LABEL_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT)
            },
        )
        addView(
            TextView(context).apply {
                text = value
                typeface = infoTypeface
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(primaryColor)
                setLineSpacing(dp(2).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            },
        )
    }

    private fun divider(verticalMargin: Int): View = View(context).apply {
        setBackgroundColor(dividerColor)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(1),
        ).apply {
            topMargin = verticalMargin
            bottomMargin = verticalMargin
            marginStart = dp(12)
            marginEnd = dp(12)
        }
    }

    private fun actionRow(action: Action): View {
        val color = primaryColor
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            foreground = roundedRippleDrawable(
                attrColor(android.R.attr.colorControlHighlight, Color.TRANSPARENT),
                dp(8).toFloat(),
            )
            isClickable = true
            setOnClickListener { action.onClick() }
            addView(
                ImageView(context).apply {
                    setImageResource(action.iconRes)
                    ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(color))
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) }
                },
            )
            addView(
                TextView(context).apply {
                    setText(action.labelRes)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTextColor(color)
                },
            )
        }
    }

    private companion object {
        const val MIN_WIDTH_DP = 168
        const val MAX_WIDTH_DP = 200
        const val LABEL_WIDTH_DP = 32
        const val CORNER_DP = 12
        const val ELEVATION_DP = 6
        const val SHADOW_PAD_DP = 8
    }
}

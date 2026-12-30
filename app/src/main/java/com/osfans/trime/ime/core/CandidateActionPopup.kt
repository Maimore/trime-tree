/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.osfans.trime.R
import com.osfans.trime.ui.theme.M3Colors
import com.osfans.trime.util.roundedRippleDrawable

/**
 * 候选长按菜单：上面是单字的只读信息（五笔/拼音），下面是各项操作。
 * 用自定义 PopupWindow 而不是 PopupMenu，因为后者的标题固定单行，信息行放不下。
 *
 * 外观按 M3 菜单：10dp 圆角 + surfaceContainer 底色 + 3dp 窗口级阴影
 * （阴影只能交给窗口，View 级 elevation 会被窗口边界裁掉），行高 48dp。
 */
class CandidateActionPopup(
    private val context: Context,
    private val anchor: View,
    private val info: List<Pair<Int, String>>,
    private val actions: List<Action>,
    /** 信息行跟随候选注释字体，字根里那些部首补充区字符才不会缺字。 */
    private val infoTypeface: Typeface = Typeface.DEFAULT,
    /** 列表项（剪贴板/草稿/收藏）用：优先贴条目下方弹；候选栏用默认的往上弹。 */
    private val preferBelow: Boolean = false,
    /** 定位基准视图，默认用 anchor。候选栏传列表容器，候选重排时弹层才不会被带着跳。 */
    private val positionView: View? = null,
    /** 相对 [positionView] 的条目矩形：left、top、width、height。 */
    private val positionOffset: IntArray? = null,
    /** 确认类浮层用：信息行放在操作行上方。 */
    private val infoAboveActions: Boolean = false,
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

    /** M3 菜单容器色，与 Compose 侧 surfaceContainer 同一资源。 */
    private val containerColor = M3Colors.container(context)
    private val itemTextColor = ContextCompat.getColor(context, R.color.m3_on_surface)

    /** 注释区上方的分隔线：onSurface 12% alpha，与 M3 菜单的分隔线同观感。 */
    private val dividerColor = Color.argb(
        0x1F,
        Color.red(itemTextColor),
        Color.green(itemTextColor),
        Color.blue(itemTextColor),
    )

    /** 行高按截图比例定死：系统菜单那套 64dp 太松，收在 48dp。 */
    private val rowHeight = dp(ROW_HEIGHT_DP)

    /** 菜单项字号沿用系统菜单项，M3 规范为 16sp。 */
    private val itemTextSize: Float

    init {
        val scaledDensity = context.resources.displayMetrics.scaledDensity
        val appearance = resIdAttr(android.R.attr.textAppearanceLargePopupMenu)
        itemTextSize =
            if (appearance == 0) {
                16f * scaledDensity
            } else {
                val ta = context.obtainStyledAttributes(appearance, intArrayOf(android.R.attr.textSize))
                ta.getDimension(0, 16f * scaledDensity).also { ta.recycle() }
            }
    }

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

    private fun resIdAttr(attr: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) tv.resourceId else 0
    }

    /** 菜单关掉时的回调，调用方用来清掉自己的引用。 */
    var onDismiss: (() -> Unit)? = null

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
            // 卡片交给窗口背景：圆角成为窗口轮廓的一部分，阴影才会跟着圆角画。
            setBackgroundDrawable(
                GradientDrawable().apply {
                    cornerRadius = dp(CORNER_DP).toFloat()
                    setColor(containerColor)
                },
            )
            // 窗口级阴影，与系统菜单同一个机制；View 级 elevation 会被窗口边界裁掉。
            elevation = dp(ELEVATION_DP).toFloat()
            isOutsideTouchable = true
            // 不抢焦点：抢焦点后再拉起造词 Activity 会和输入法互相抢焦，形成闪屏
            isFocusable = false
            setOnDismissListener {
                popup = null
                onDismiss?.invoke()
            }
        }
        val height = content.measuredHeight
        val metrics = context.resources.displayMetrics
        // 一律相对视图弹（showAsDropDown），输入法窗口本身有偏移，绝对坐标会算错。
        val base = positionView ?: anchor
        val baseLocation = IntArray(2)
        base.getLocationOnScreen(baseLocation)
        val itemLeft = baseLocation[0] + (positionOffset?.getOrNull(0) ?: 0)
        val itemTop = baseLocation[1] + (positionOffset?.getOrNull(1) ?: 0)
        val itemHeight = positionOffset?.getOrNull(3) ?: anchor.height
        // 以锚点所在窗口的可见矩形为边界：横屏输入法窗口只占屏幕一侧，
        // 用全屏尺寸定位会把菜单放到窗口外，被窗口边界裁掉。
        val host = base.rootView
        val hostLocation = IntArray(2)
        host.getLocationOnScreen(hostLocation)
        val inset = dp(8)
        val winLeft = (hostLocation[0] + inset).coerceAtLeast(inset)
        val winTop = (hostLocation[1] + inset).coerceAtLeast(inset)
        val winRight = (hostLocation[0] + host.width - inset).coerceAtMost(metrics.widthPixels - inset)
        val winBottom = (hostLocation[1] + host.height - inset).coerceAtMost(metrics.heightPixels - inset)
        val spaceAbove = itemTop - winTop
        val spaceBelow = winBottom - (itemTop + itemHeight)
        val top =
            when {
                // 列表项：先放条目下方，放不下再往上，都不压住本行
                preferBelow -> if (spaceBelow >= height) itemTop + itemHeight else itemTop - height
                // 候选栏贴着键盘上方，默认往上弹；上方放不下才往下
                spaceAbove >= height -> itemTop - height
                else -> itemTop + itemHeight
            }
        val clampedTop = top.coerceIn(winTop, (winBottom - height).coerceAtLeast(winTop))
        val clampedLeft = itemLeft.coerceIn(winLeft, (winRight - width).coerceAtLeast(winLeft))
        window.showAsDropDown(base, clampedLeft - baseLocation[0], clampedTop - (baseLocation[1] + base.height))
        popup = window
    }

    private fun buildContent(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // 卡片由窗口背景画，这里只留 [CARD_INSET_DP]，
        // 方角的按压高亮才不会压到窗口圆角上（系统菜单同一个手法）。
        setPadding(dp(CARD_INSET_DP), dp(CARD_INSET_DP), dp(CARD_INSET_DP), dp(CARD_INSET_DP))
        val infoBlock = {
            info.forEach { (labelRes, value) ->
                addView(infoRow(if (labelRes == 0) "" else context.getString(labelRes), value))
            }
        }
        if (info.isNotEmpty() && infoAboveActions) {
            // 确认类卡片：文字与按钮之间不画分隔线
            infoBlock()
            actions.forEach { addView(actionRow(it)) }
        } else {
            actions.forEach { addView(actionRow(it)) }
            if (info.isNotEmpty()) {
                addView(divider(dp(5)))
                infoBlock()
            }
        }
    }

    private fun infoRow(label: String, value: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(12), dp(4), dp(12), dp(18))
        if (label.isNotEmpty()) {
            addView(
                TextView(context).apply {
                    text = label
                    typeface = infoTypeface
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(secondaryColor)
                    setPadding(0, dp(2), 0, 0)
                    layoutParams =
                        LinearLayout.LayoutParams(dp(LABEL_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT)
                },
            )
        }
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

    private fun actionRow(action: Action): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = rowHeight
        setPadding(dp(12), dp(4), dp(12), dp(4))
        // 按压高亮横铺整行，圆角只由窗口背景负责
        foreground = roundedRippleDrawable(
            attrColor(android.R.attr.colorControlHighlight, Color.TRANSPARENT),
            0f,
        )
        isClickable = true
        setOnClickListener {
            // 先关菜单再执行，避免菜单和新拉起的界面同时抢焦点
            dismiss()
            action.onClick()
        }
        if (action.iconRes != 0) {
            addView(
                ImageView(context).apply {
                    setImageResource(action.iconRes)
                    ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(itemTextColor))
                    layoutParams =
                        LinearLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP)).apply { marginEnd = dp(12) }
                },
            )
        }
        addView(
            TextView(context).apply {
                setText(action.labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize)
                setTextColor(itemTextColor)
            },
        )
    }

    private companion object {
        const val MIN_WIDTH_DP = 168
        const val MAX_WIDTH_DP = 200
        const val LABEL_WIDTH_DP = 32
        const val ROW_HEIGHT_DP = 48
        const val CORNER_DP = 10
        const val ICON_DP = 24
        const val ELEVATION_DP = 3
        const val CARD_INSET_DP = 2
    }
}

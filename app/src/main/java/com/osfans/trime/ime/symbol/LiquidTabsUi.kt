// SPDX-FileCopyrightText: 2015 - 2026 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.symbol

import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chad.library.adapter4.BaseQuickAdapter
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.data.theme.model.LiquidKeyboard
import com.osfans.trime.ime.core.FloatingUiScale
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.util.roundedRippleDrawable
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.gravityCenter
import splitties.views.recyclerview.horizontalLayoutManager
import splitties.views.dsl.recyclerview.recyclerView
import kotlin.math.abs

class LiquidTabsUi(
    override val ctx: Context,
    private val scope: ThemeScope,
) : Ui {
    private val theme: Theme get() = scope.theme

    inner class TabUi : Ui {
        override val ctx = this@LiquidTabsUi.ctx
        private val cornerRadius = ctx.dp(theme.style.candidateCornerRadius)
        private val basePadding = theme.style.candidatePadding
        private val baseHeight = theme.style.candidateViewHeight

        val text =
            textView {
                textSize = theme.style.candidateTextSize
                typeface = theme.fonts.candidate
                setTextColor(scope.colors.candidateTextColor)
                gravity = gravityCenter
            }

        /**
         * 文字高亮只包住文字本体，尺寸与候选高亮一致：
         * 高度 = candidate_view_height、左右内边距 = candidate_padding，
         * 居中放在整格触控区域里，不再把整格铺满。
         */
        private val content =
            frameLayout {
                add(
                    text,
                    lParams {
                        gravity = gravityCenter
                    },
                )
                background =
                    roundedRippleDrawable(scope.colors.hilitedCandidateBackColor, cornerRadius)
            }

        override val root =
            view(::GestureFrame) {
                minimumWidth = dp(40)
                add(
                    content,
                    lParams(wrapContent, dp(baseHeight)) {
                        gravity = gravityCenter
                    },
                )
                // 高亮和点击水波纹都只在 content（文字胶囊）上，root 不再叠一层背景，
                // 避免按下/选中时外层大胶囊 + 内层小胶囊形成重影。
            }

        fun setText(str: String) {
            text.text = str
        }

        /**
         * 悬浮系数必须每次 bind 现取：RecyclerView 复用 holder，
         * 要是在构造时抓一次，先建的和后建的会停在不同的系数上，字号就一大一小。
         */
        fun applyScale(scale: Float) {
            text.textSize = theme.style.candidateTextSize * scale
            root.minimumWidth = ctx.dp((40 * scale).toInt())
            val padding = ctx.dp((basePadding * scale).toInt())
            content.setPadding(padding, 0, padding, 0)
            content.layoutParams.height = ctx.dp((baseHeight * scale).toInt())
        }

        fun setActive(active: Boolean) {
            val color =
                if (active) scope.colors.hilitedCandidateTextColor else scope.colors.candidateTextColor
            val contentColor =
                if (active) scope.colors.hilitedCandidateBackColor else Color.TRANSPARENT
            text.setTextColor(color)
            content.background =
                roundedRippleDrawable(scope.colors.hilitedCandidateBackColor, cornerRadius, contentColor)
        }
    }

    private var onTabClick: ((Int) -> Unit)? = null

    private var activePosition = -1

    private class TabUiHolder(
        val ui: TabUi,
    ) : RecyclerView.ViewHolder(ui.root)

    private val adapter by lazy {
        object : BaseQuickAdapter<LiquidKeyboard.Tag, TabUiHolder>() {
            private var selected = -1

            override fun onCreateViewHolder(
                context: Context,
                parent: ViewGroup,
                viewType: Int,
            ) = TabUiHolder(TabUi())

            override fun onBindViewHolder(
                holder: TabUiHolder,
                position: Int,
                item: LiquidKeyboard.Tag?,
            ) {
                holder.ui.apply {
                    setText(item!!.label)
                    applyScale(FloatingUiScale.factor)
                    setActive(position == selected)
                    root.run {
                        layoutParams = ViewGroup.LayoutParams(wrapContent, matchParent)
                    }
                }
            }

            override fun submitList(list: List<LiquidKeyboard.Tag>?, commitCallback: Runnable?) {
                selected = -1
                super.submitList(list, commitCallback)
            }

            fun activateTab(position: Int) {
                if (position == selected) return
                notifyItemChanged(selected)
                selected = position
                notifyItemChanged(position)
            }
        }.apply {
            setOnItemClickListener { _, _, position ->
                onTabClick?.invoke(position)
            }
        }
    }

    override val root =
        recyclerView {
            layoutManager = horizontalLayoutManager()
            adapter = this@LiquidTabsUi.adapter
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            itemAnimator = null
            clipToPadding = false
            val pad = ctx.dp((SIDE_PADDING_DP * FloatingUiScale.factor).toInt())
            setPadding(pad, 0, pad, 0)
            addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(
                        recyclerView: RecyclerView,
                        newState: Int,
                    ) {
                        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                            snapToTabBoundary()
                        }
                    }
                },
            )
        }

    /**
     * 松手/惯性结束后吸附到最近的 Tab 起始边界，避免静止时留下半截 Tab。
     * 只吸附到项起点，不做居中。
     */
    private fun snapToTabBoundary() {
        val rv = root
        if (rv.childCount == 0) return
        if (!rv.canScrollHorizontally(-1) && !rv.canScrollHorizontally(1)) return
        val paddingStart = rv.paddingLeft
        var bestLeft = 0
        var bestDist = Int.MAX_VALUE
        for (i in 0 until rv.childCount) {
            val left = rv.getChildAt(i).left
            val dist = abs(left - paddingStart)
            if (dist < bestDist) {
                bestDist = dist
                bestLeft = left
            }
        }
        val delta = bestLeft - paddingStart
        if (abs(delta) <= 1) return
        // 到边界了就不再往超范围方向滚，避免反复触发 idle。
        if (delta > 0 && !rv.canScrollHorizontally(1)) return
        if (delta < 0 && !rv.canScrollHorizontally(-1)) return
        rv.smoothScrollBy(delta, 0)
    }

    private fun applySidePadding() {
        val pad = ctx.dp((SIDE_PADDING_DP * FloatingUiScale.factor).toInt())
        root.setPadding(pad, 0, pad, 0)
    }

    fun setTags(tags: List<LiquidKeyboard.Tag>) {
        activePosition = -1
        adapter.submitList(tags)
    }

    fun activateTab(index: Int) {
        activePosition = index
        adapter.activateTab(index)
        root.post { scrollActiveIntoView() }
    }

    /** 高亮 Tab 滑出可视区时，把它拉回可视区边缘。 */
    private fun scrollActiveIntoView() {
        if (activePosition < 0 || activePosition >= adapter.itemCount) return
        val lm = root.layoutManager as? LinearLayoutManager ?: return
        val child = lm.findViewByPosition(activePosition) ?: run {
            root.scrollToPosition(activePosition)
            return
        }
        val left = root.paddingLeft
        val right = root.width - root.paddingRight
        if (child.left < left || child.right > right) {
            root.scrollToPosition(activePosition)
        }
    }

    fun setOnTabClickListener(listener: ((Int) -> Unit)? = null) {
        onTabClick = listener
    }

    /** 悬浮卡缩放：重建每个 tab，字号与最小宽度按新的系数算。 */
    fun applyFloatingScale() {
        applySidePadding()
        adapter.notifyDataSetChanged()
    }

    /** Restyles the tabs after a scheme switch; rows re-apply colors on rebind. */
    fun refreshColors() {
        adapter.notifyDataSetChanged()
    }

    private companion object {
        /** 流式 Tab 行两端缩进（dp）。 */
        const val SIDE_PADDING_DP = 4
    }
}
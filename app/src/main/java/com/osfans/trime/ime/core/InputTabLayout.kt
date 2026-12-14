/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import androidx.viewpager2.widget.ViewPager2
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.util.alpha
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.view
import splitties.views.gravityCenter

class InputTabLayout(context: Context) : LinearLayout(context) {
    inner class TabUi : Ui {
        override val ctx: Context = this@InputTabLayout.context

        var position: Int = -1

        val label = textView()

        override val root = view(::GestureFrame) {
            add(
                label,
                lParams {
                    gravity = gravityCenter
                },
            )
        }

        fun setLabel(str: String) {
            label.text = str
        }

        /** 主题色；高亮只是在这上面套一个透明度，不能拿当前颜色反复乘。 */
        private var baseColor: Int? = null
        private var isActive = false

        fun setColor(color: Int) {
            baseColor = color
            applyActive()
        }

        fun setActive(active: Boolean) {
            isActive = active
            if (baseColor == null) baseColor = label.currentTextColor
            applyActive()
        }

        private fun applyActive() {
            val color = baseColor ?: return
            label.setTextColor(color.alpha(if (isActive) 1f else 0.5f))
        }
    }

    private var tabs: Array<TabUi> = arrayOf()
    private var selected = -1

    private var onPageChangeCallback: ViewPager2.OnPageChangeCallback? = null

    fun onConfigureTab(pager: ViewPager2, setup: (TabUi, Int) -> Unit) {
        onPageChangeCallback?.let { pager.unregisterOnPageChangeCallback(it) }
        tabs.forEach { removeView(it.root) }
        selected = -1
        val adapter = pager.adapter
        if (adapter == null) return
        val adapterCount = adapter.itemCount
        if (adapterCount <= 0) return
        tabs = Array(adapterCount) {
            TabUi().apply {
                position = it
                setup(this, it)
                setActive(false)
            }
        }
        tabs.forEachIndexed { i, tabUi ->
            add(
                tabUi.root,
                lParams {
                    gravity = Gravity.CENTER_VERTICAL
                    setMargins(dp(4), 0, dp(4), 0)
                },
            )
            tabUi.root.setOnClickListener {
                pager.setCurrentItem(i, false)
            }
        }
        val callback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                activateTab(position)
            }
        }
        onPageChangeCallback = callback
        pager.registerOnPageChangeCallback(callback)
        // ViewPager2 只在"页面真的变了"时回调：首次进来停在当前页（initialTab == currentItem），
        // 就没人点亮标题，看着像高亮失效。
        activateTab(pager.currentItem)
    }

    /** Re-runs [setup] on the existing tabs, e.g. to re-apply scheme colors. */
    fun reconfigureTabs(setup: (TabUi, Int) -> Unit) {
        tabs.forEach { tabUi ->
            setup(tabUi, tabUi.position)
            // setup 会重设颜色，选中态要跟着补回来，否则换配色后整排一样亮。
            tabUi.setActive(tabUi.position == selected)
        }
    }

    private fun activateTab(index: Int) {
        if (index == selected) return
        if (selected >= 0) {
            tabs[selected].setActive(false)
        }
        tabs[index].setActive(true)
        selected = index
    }
}

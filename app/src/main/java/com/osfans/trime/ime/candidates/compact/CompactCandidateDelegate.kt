/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.candidates.compact

import android.content.res.Configuration
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.view.ContextThemeWrapper
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.FlexboxLayoutManager
import com.osfans.trime.R
import com.osfans.trime.core.Candidates
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.candidates.unrolled.decoration.FlexboxVerticalDecoration
import com.osfans.trime.ime.core.InputView
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.recyclerview.recyclerView
import kotlin.math.max

class CompactCandidateDelegate(override val di: DI) :
    DIAware,
    InputBroadcastReceiver {
    private val context: ContextThemeWrapper by instance()
    private val rime: RimeConnection by instance()
    private val scope: ThemeScope by instance()
    private val inputView: InputView by instance()

    private val theme: Theme
        get() = scope.theme

    private val fillStyle by AppPrefs.defaultInstance().keyboard.horizontalCandidateMode

    private val maxSpanCountPref by lazy {
        AppPrefs.defaultInstance().keyboard.run {
            if (context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                maxSpanCount
            } else {
                maxSpanCountLandscape
            }
        }
    }

    private var layoutMinWidth = 0
    private var layoutFlexGrow = 0f

    /**
     * (for [CompactCandidateMode.AUTO_FILL] only)
     * Second layout pass is needed when:
     * [^1] total candidates count < maxSpanCount && [^2] RecyclerView cannot display all of them
     * In that case, displayed candidates should be stretched evenly (by setting flexGrow to 1.0f).
     */
    private var secondLayoutPassNeeded = false
    private var secondLayoutPassDone = false

    private var canExpand = false

    /**
     * 同一次组字里只要溢出过一次，展开钮就一直留着。
     *
     * 悬浮/停靠来回切时，卡片宽度和条目尺寸是一起变的，逐次按几何采样会在
     * "刚好全部放得下"的边界上跳来跳去，按钮就闪来闪去。
     * 组字结束（候选清空）时清零，短组字全程放得下就从头到尾不出现。
     */
    private var overflowedThisComposition = false

    /**
     * Whether some candidates are not laid out in the row, i.e. expanding would
     * show more. Only the unroll button reads it.
     */
    var onCanExpandChanged: ((Boolean) -> Unit)? = null

    /**
     * The last bulk the row was given. The expanded page seeds itself from it
     * instead of reaching into the adapter that the row's RecyclerView holds.
     */
    var latestBulk: Candidates.Bulk? = null
        private set

    /** Restyles the compact list after a scheme switch; visible rows re-bind. */

    // 悬浮缩放后重建行，让每个 item 按新系数重算字号与行高。
    fun applyFloatingScale() {
        adapter.notifyDataSetChanged()
        // 宽度和条目尺寸同时变了，等这一帧布局落定再按新几何重算一次。
        view.post { refreshCanExpand() }
    }

    fun refreshColors() {
        separatorDrawable.paint.color = scope.colors.candidateSeparatorColor
        adapter.notifyDataSetChanged()
    }

    val adapter by lazy {
        CompactCandidateViewAdapter(scope).apply {
            setOnItemClickListener { _, _, position ->
                rime.launchOnReady { it.selectCandidate(position, global = true) }
            }
            setOnItemLongClickListener { _, view, position ->
                inputView.showCandidateActionMenu(position, items[position].text, view, global = true)
                true
            }
        }
    }

    val layoutManager by lazy {
        object : FlexboxLayoutManager(context) {
            override fun canScrollHorizontally(): Boolean = false

            override fun canScrollVertically(): Boolean = false

            override fun onLayoutCompleted(state: RecyclerView.State?) {
                super.onLayoutCompleted(state)
                val cnt = childCount
                if (secondLayoutPassNeeded) {
                    if (cnt < adapter.itemCount) {
                        // [^2] RecyclerView can't display all candidates
                        // update LayoutParams in onLayoutCompleted would trigger another
                        // onLayoutCompleted, skip the second one to avoid infinite loop
                        if (secondLayoutPassDone) return
                        secondLayoutPassDone = true
                        for (i in 0 until cnt) {
                            getChildAt(i)!!.updateLayoutParams<LayoutParams> {
                                flexGrow = 1f
                            }
                        }
                    } else {
                        secondLayoutPassNeeded = false
                    }
                }
                // The row does not scroll, so a candidate that is not laid out
                // can only be reached through the expanded page.
                refreshCanExpand()
            }
        }
    }

    /**
     * 展开钮的唯一判据：本行不滚动，放不下的候选照样被摆到可视区外，
     * childCount 一直等于 itemCount，拿它去比只会恒假，所以只能数
     * "四条边都落在栏里"的子项。
     */
    private fun refreshCanExpand() {
        // 还没量过尺寸时几何没有意义，等 onLayoutCompleted 再来。
        if (view.width <= 0 || view.height <= 0) return
        val overflow =
            adapter.itemCount > 0 &&
                (visibleCandidateCount() < adapter.itemCount || adapter.total > adapter.itemCount)
        if (overflow) overflowedThisComposition = true
        setCanExpand(adapter.itemCount > 0 && (overflow || overflowedThisComposition))
    }

    /** 完全落在可视区里的子项个数；横向溢出的、被裁掉的都不算。 */
    private fun visibleCandidateCount(): Int {
        val rv = view
        val left = rv.paddingLeft
        val top = rv.paddingTop
        val right = rv.width - rv.paddingRight
        val bottom = rv.height - rv.paddingBottom
        if (right <= left || bottom <= top) return 0
        var count = 0
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i) ?: continue
            if (child.left >= left &&
                child.right <= right &&
                child.top >= top &&
                child.bottom <= bottom
            ) {
                count++
            }
        }
        return count
    }

    private val separatorDrawable by lazy {
        ShapeDrawable(RectShape()).apply {
            val spacing = theme.style.candidateSpacing
            val intrinsicSize = max(spacing, context.dp(spacing)).toInt()
            intrinsicWidth = intrinsicSize
            intrinsicHeight = intrinsicSize
            paint.color = scope.colors.candidateSeparatorColor
        }
    }

    val view by lazy {
        object : RecyclerView(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                if (fillStyle == CompactCandidateMode.AUTO_FILL) {
                    val maxSpanCount = maxSpanCountPref.getValue()
                    layoutMinWidth = w / maxSpanCount - separatorDrawable.intrinsicWidth
                }
            }
        }
        context.recyclerView(R.id.candidate_view) {
            itemAnimator = null
            isFocusable = false
            isFocusableInTouchMode = false
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                defaultFocusHighlightEnabled = false
            }
            adapter = this@CompactCandidateDelegate.adapter
            layoutManager = this@CompactCandidateDelegate.layoutManager
            addItemDecoration(FlexboxVerticalDecoration(separatorDrawable))
        }
    }

    override fun onCandidateListUpdate(data: Candidates.Bulk) {
        latestBulk = data
        val (total, highlighted, candidates) = data

        val maxSpanCount = maxSpanCountPref.getValue()

        when (fillStyle) {
            CompactCandidateMode.NEVER_FILL -> {
                layoutMinWidth = 0
                layoutFlexGrow = 0f
                secondLayoutPassNeeded = false
            }

            CompactCandidateMode.AUTO_FILL -> {
                layoutMinWidth = view.width / maxSpanCount - separatorDrawable.intrinsicWidth
                layoutFlexGrow = if (candidates.size < maxSpanCount) 0f else 1f
                // [^1] total candidates count < maxSpanCount
                secondLayoutPassNeeded = candidates.size < maxSpanCount
                secondLayoutPassDone = false
            }

            CompactCandidateMode.ALWAYS_FILL -> {
                layoutMinWidth = 0
                layoutFlexGrow = 1f
                secondLayoutPassNeeded = false
            }
        }

        adapter.updateLayoutParams(layoutMinWidth, layoutFlexGrow)
        adapter.updateCandidates(candidates, total, highlighted)

        // An empty list may not trigger `FlexboxLayoutManager#onLayoutCompleted()`.
        if (candidates.isEmpty()) {
            overflowedThisComposition = false
            setCanExpand(false)
        }
    }

    private fun setCanExpand(value: Boolean) {
        if (canExpand == value) return
        canExpand = value
        onCanExpandChanged?.invoke(value)
    }
}

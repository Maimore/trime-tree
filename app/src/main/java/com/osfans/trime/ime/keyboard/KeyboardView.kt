/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.widget.FrameLayout
import androidx.core.view.children
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.ime.broadcast.EnterKeyDisplayDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.popup.PopupDelegate

// TODO: move layout calculation responsibilities from Keyboard to KeyboardView using ConstraintLayout
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val theme: Theme,
    private val keyboard: Keyboard,
    override val popup: PopupDelegate,
    override val service: TrimeInputMethodService,
    private val keyboardActionListener: KeyboardActionListener,
    private val enterKeyDisplay: EnterKeyDisplayDelegate,
) : FrameLayout(context), KeyViewHost {

    private val keys get() = keyboard.keys

    override val labelEnter: String
        get() = enterKeyDisplay.keyLabel

    /** 悬浮缩放系数，1f 表示停靠状态。 */
    internal val textScaleFactor: Float = keyboard.textScaleFactor
    override val keyTextSize = theme.style.keyTextSize
    override val composingTextSize = theme.style.composingTextSize
    override val keyLongTextSize = theme.style.keyLongTextSize.takeIf { it > 0 } ?: keyTextSize
    override val symbolTextSize = theme.style.symbolTextSize.takeIf { it > 0 } ?: keyTextSize
    override val popupOnKeyPress by AppPrefs.defaultInstance().keyboard.popupOnKeyPress
    override val hookShiftArrow: Boolean by AppPrefs.defaultInstance().keyboard.hookShiftArrow
    override val hideKeySymbol: Boolean by AppPrefs.defaultInstance().keyboard.hideKeySymbol
    override val hideKeyHint: Boolean by AppPrefs.defaultInstance().keyboard.hideKeyHint

    /**
     * 按悬浮缩放系数换算字号。停靠时就是主题原值，悬浮卡缩小时键字同比缩小。
     */
    override fun scaledTextSize(size: Float): Float = size * textScaleFactor

    /** 主题里的偏移量（dp）也要同比缩，否则缩小的键上符号会跑出边界。 */
    override fun scaledOffset(value: Float): Float = value * textScaleFactor

    init {
        setWillNotDraw(false)
        buildKeyViews()
    }

    private fun buildKeyViews() {
        removeAllViews()

        keys.forEachIndexed { index, key ->
            val keyView = createKeyView(index, key)
            addView(keyView)
        }
    }

    private fun createKeyView(index: Int, key: Key): KeyView = KeyView(context, theme, key, keyboard, this, keyboardActionListener).apply {
        id = index

        val totalWidth = key.width + key.extraWidthLeft + key.extraWidthRight
        layoutParams = LayoutParams(totalWidth, key.height)

        translationX = (key.x - key.extraWidthLeft).toFloat()
        translationY = key.y.toFloat()

        setPadding(
            keyboard.horizontalGap / 2 + key.extraWidthLeft,
            keyboard.verticalGap / 2,
            keyboard.horizontalGap / 2 + key.extraWidthRight,
            keyboard.verticalGap / 2,
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fullWidth = keyboard.minWidth + paddingLeft + paddingRight
        val fullHeight = keyboard.height + paddingTop + paddingBottom

        val measuredWidth = minOf(
            MeasureSpec.getSize(widthMeasureSpec),
            fullWidth,
        )

        measureChildren(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(measuredWidth, fullHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
    }

    override fun invalidateAllKeys() {
        children.forEach { it.invalidate() }
    }

    fun invalidateKeyByIndex(index: Int) {
        getChildAt(index)?.invalidate()
    }

    val isCapsOn: Boolean
        get() = keyboard.mShiftKey?.isOn == true

    fun onDetach() {
        popup.dismissAll()
    }
}

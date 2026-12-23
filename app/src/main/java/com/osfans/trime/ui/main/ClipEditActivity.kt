/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import androidx.core.view.doOnLayout
import com.osfans.trime.R
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.clip.DraftHelper
import com.osfans.trime.data.clip.FavoriteHelper
import com.osfans.trime.data.userdict.UserPhraseStore
import com.osfans.trime.databinding.ActivityClipEditBinding
import com.osfans.trime.databinding.ActivityCreateWordBinding
import com.osfans.trime.ime.keyboard.FloatingKeyboardBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.systemservices.inputMethodManager
import timber.log.Timber

class ClipEditActivity : Activity() {
    private val scope: CoroutineScope = MainScope()
    private var entityId: Int = -1
    private lateinit var editText: EditText
    private var wordBinding: ActivityCreateWordBinding? = null
    private var clipType: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val type = intent.getStringExtra(CLIP_TYPE)
        clipType = type
        if (type == CREATE_WORD) {
            val binding = ActivityCreateWordBinding.inflate(layoutInflater)
            wordBinding = binding
            setContentView(binding.root)
            setupSheetCard()
            binding.createWordTitle.text = getString(R.string.create_word)
            binding.createWordCancel.setOnClickListener { finish() }
            binding.createWordOk.setOnClickListener { finishEditing() }
            // 与其他编辑窗一致：打开即聚焦首个输入框并弹出键盘
            binding.createWordCode.requestFocus()
            inputMethodManager.showSoftInput(binding.createWordCode, 0)
            return
        }
        val binding =
            ActivityClipEditBinding.inflate(layoutInflater).apply {
                editText = clipEditText
                editTitle.text = getString(R.string.edit)
                clipEditCancel.setOnClickListener { finish() }
                clipEditOk.setOnClickListener { finishEditing() }
            }
        setContentView(binding.root)
        setupSheetCard()
        inputMethodManager.showSoftInput(editText, 0)
        processIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        FloatingKeyboardBridge.onChanged = { sheetCard?.post { layoutSheetCard() } }
    }

    override fun onPause() {
        FloatingKeyboardBridge.onChanged = null
        super.onPause()
    }

    private var sheetCard: View? = null

    private fun setupSheetCard() {
        val card = findViewById<View>(R.id.sheet_card) ?: return
        sheetCard = card
        // 等真正布局完再算：之前用 post 时内容区还没量出宽度，会直接放弃、保持满屏宽
        card.doOnLayout { layoutSheetCard() }
    }

    /**
     * 停靠时卡片贴底；悬浮时按键盘矩形避让——先贴顶（键盘在上层，上方空区最稳），
     * 键盘占满高度（横屏）再贴侧边，最后才贴键盘边。
     */
    private fun layoutSheetCard() {
        val card = sheetCard ?: return
        val params = card.layoutParams as? FrameLayout.LayoutParams ?: return
        val root = findViewById<View>(android.R.id.content) ?: return
        if (root.width <= 0 || root.height <= 0) return
        val density = resources.displayMetrics.density
        val gap = (SHEET_GAP_DP * density).toInt()
        val sideGap = (SHEET_SIDE_GAP_DP * density).toInt()

        val rootLocation = IntArray(2)
        root.getLocationOnScreen(rootLocation)
        val keyboard = Rect()
        val floating = FloatingKeyboardBridge.copyBounds(keyboard)
        val kbLeft = if (floating) keyboard.left - rootLocation[0] else 0
        val kbTop = if (floating) keyboard.top - rootLocation[1] else root.height
        val kbRight = if (floating) keyboard.right - rootLocation[0] else root.width
        val kbBottom = if (floating) keyboard.bottom - rootLocation[1] else root.height

        var gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        var width = (root.width * SHEET_WIDTH_PERCENT).toInt()
        var marginStart = 0
        var marginEnd = 0
        var marginTop = 0
        var marginBottom = gap

        if (floating) {
            val leftSpace = kbLeft.coerceAtLeast(0)
            val rightSpace = (root.width - kbRight).coerceAtLeast(0)
            val topSpace = kbTop.coerceAtLeast(0)
            val bottomSpace = (root.height - kbBottom).coerceAtLeast(0)
            // 贴顶优先：悬浮键盘压在窗口上层，把卡片放到键盘上方的空区最稳
            val topFits = topSpace >= card.height + gap * 2
            // 侧边只在键盘占了大半高度（横屏）时才用，且宽度不超过 85%
            val sideWidth =
                maxOf(leftSpace, rightSpace).coerceAtMost((root.width * SHEET_MAX_SIDE_PERCENT).toInt()) -
                    sideGap * 2
            if (topFits) {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                marginTop = gap
                marginBottom = 0
            } else if (sideWidth >= (SHEET_MIN_SIDE_DP * density).toInt()) {
                gravity = if (leftSpace >= rightSpace) {
                    Gravity.START or Gravity.CENTER_VERTICAL
                } else {
                    Gravity.END or Gravity.CENTER_VERTICAL
                }
                width = sideWidth
                marginStart = sideGap
                marginEnd = sideGap
                marginBottom = 0
            } else if (topSpace >= bottomSpace) {
                // 上方空间不够也要贴着键盘上沿，而不是掉到屏幕底
                marginBottom = (root.height - kbTop).coerceAtLeast(0) + gap
            } else {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                marginTop = kbBottom.coerceAtLeast(0) + gap
                marginBottom = 0
            }
        }

        // 上下两种摆放都不能把卡片顶出屏幕
        val roomForVertical = (root.height - card.height).coerceAtLeast(gap)
        if (gravity and Gravity.BOTTOM != 0) marginBottom = marginBottom.coerceAtMost(roomForVertical)
        if (gravity and Gravity.TOP != 0) marginTop = marginTop.coerceAtMost(roomForVertical)

        val changed = params.gravity != gravity ||
            params.width != width ||
            params.height != FrameLayout.LayoutParams.WRAP_CONTENT ||
            params.leftMargin != marginStart ||
            params.rightMargin != marginEnd ||
            params.topMargin != marginTop ||
            params.bottomMargin != marginBottom
        if (changed) {
            params.gravity = gravity
            params.width = width
            params.height = FrameLayout.LayoutParams.WRAP_CONTENT
            params.leftMargin = marginStart
            params.rightMargin = marginEnd
            params.topMargin = marginTop
            params.bottomMargin = marginBottom
            card.requestLayout()
        }
    }

    private fun finishEditing() {
        wordBinding?.let { return submitWord(it) }
        val str = editText.editableText.toString()
        scope.launch {
            when (clipType) {
                FROM_CLIPBOARD -> ClipboardHelper.updateText(entityId, str)
                FROM_COLLECTION -> FavoriteHelper.updateText(entityId, str)
                FROM_DRAFT -> DraftHelper.updateText(entityId, str)
                else -> {}
            }
        }
        finish()
    }

    private fun submitWord(binding: ActivityCreateWordBinding) {
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    UserPhraseStore.save(
                        binding.createWordText.text.toString(),
                        binding.createWordCode.text.toString(),
                    )
                }
            when (result) {
                is UserPhraseStore.Result.Saved -> {
                    Toast.makeText(this@ClipEditActivity, R.string.create_word_saved, Toast.LENGTH_SHORT)
                        .show()
                    finish()
                }
                is UserPhraseStore.Result.Duplicated ->
                    showWordStatus(binding, getString(R.string.create_word_exists_fmt, result.word))
                is UserPhraseStore.Result.Rejected ->
                    showWordStatus(
                        binding,
                        getString(
                            when (result.reason) {
                                UserPhraseStore.Reason.EMPTY_WORD -> R.string.create_word_empty
                                UserPhraseStore.Reason.TOO_LONG -> R.string.create_word_too_long
                                UserPhraseStore.Reason.BAD_CODE -> R.string.create_word_bad_code
                            },
                        ),
                    )
                UserPhraseStore.Result.Failed -> showWordStatus(binding, getString(R.string.create_word_failed))
            }
        }
    }

    private fun showWordStatus(
        binding: ActivityCreateWordBinding,
        message: String,
    ) {
        binding.createWordStatus.text = message
        binding.createWordStatus.visibility = View.VISIBLE
    }

    private fun setEntity(
        id: Int,
        text: String,
    ) {
        entityId = id
        editText.setText(text)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        processIntent(intent)
    }

    private fun processIntent(intent: Intent) {
        scope.launch {
            intent.run {
                val clipType = intent.getStringExtra(CLIP_TYPE) ?: return@launch
                val entityId = getIntExtra(ENTITY_ID, -1)
                Timber.d("processIntent: id=$entityId, type=$clipType")
                when (clipType) {
                    FROM_CLIPBOARD ->
                        ClipboardHelper.get(entityId)?.let {
                            this@ClipEditActivity.clipType = clipType
                            setEntity(it.id, it.text)
                        }

                    FROM_COLLECTION ->
                        FavoriteHelper.get(entityId)?.let {
                            this@ClipEditActivity.clipType = clipType
                            setEntity(it.id, it.text)
                        }

                    FROM_DRAFT ->
                        DraftHelper.get(entityId)?.let {
                            this@ClipEditActivity.clipType = clipType
                            setEntity(it.id, it.text)
                        }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        /** 卡片与键盘（或屏幕底边）之间的间距。 */
        private const val SHEET_GAP_DP = 40

        /** 贴左侧/右侧时与屏幕边的间距。 */
        private const val SHEET_SIDE_GAP_DP = 16

        /** 停靠时卡片宽度占内容区的比例，与原先浮动窗的左右留边一致。 */
        private const val SHEET_WIDTH_PERCENT = 0.75f

        /** 侧边空区域至少要能放下这么宽的卡片，否则改为贴顶。 */
        private const val SHEET_MIN_SIDE_DP = 180

        /** 贴侧边时卡片宽度上限（占内容区），再宽就说明键盘不在侧边。 */
        private const val SHEET_MAX_SIDE_PERCENT = 0.85f

        const val ENTITY_ID = "id"
        const val CLIP_TYPE = "clip_type"
        const val FROM_CLIPBOARD = "from_clipboard"
        const val FROM_COLLECTION = "from_collection"
        const val FROM_DRAFT = "from_draft"
        const val CREATE_WORD = "from_create_word"
    }
}

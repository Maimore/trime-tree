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
import com.osfans.trime.ime.core.TrimeInputMethodService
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
        // 先按屏宽给个正确宽度，第一帧就不是满屏；量出键盘位置前先藏着，避免整宽闪一下
        (card.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.width = (resources.displayMetrics.widthPixels * SHEET_WIDTH_PERCENT).toInt()
            card.layoutParams = it
        }
        card.visibility = View.INVISIBLE
        card.doOnLayout {
            layoutSheetCard()
            if (card.visibility != View.VISIBLE) card.visibility = View.VISIBLE
        }
        card.postDelayed({ if (card.visibility != View.VISIBLE) card.visibility = View.VISIBLE }, 400)
    }

    /**
     * 停靠：贴底、75% 宽、留 40dp。悬浮键盘压在应用窗口上层，只能避让：
     * 竖屏贴键盘上沿，横屏贴键盘左侧（键盘在左则贴右）。
     */
    private fun layoutSheetCard() {
        val card = sheetCard ?: return
        val params = card.layoutParams as? FrameLayout.LayoutParams ?: return
        val root = findViewById<View>(android.R.id.content) ?: return
        if (root.width <= 0 || root.height <= 0) return
        val density = resources.displayMetrics.density
        val gap = (SHEET_GAP_DP * density).toInt()
        val sideGap = (SHEET_SIDE_GAP_DP * density).toInt()
        val minTop = (8 * density).toInt()

        val rootLocation = IntArray(2)
        root.getLocationOnScreen(rootLocation)
        val keyboard = Rect()
        // 同步问服务要键盘矩形：bridge 的发布时机靠不住，旋转后可能还是旧值
        val floating =
            TrimeInputMethodService.instance?.currentFloatingBounds(keyboard) == true
        val kbLeft = if (floating) keyboard.left - rootLocation[0] else 0
        val kbRight = if (floating) keyboard.right - rootLocation[0] else root.width
        val kbTop = if (floating) keyboard.top - rootLocation[1] else root.height

        var gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        var width = (root.width * SHEET_WIDTH_PERCENT).toInt()
        var marginStart = 0
        var marginEnd = 0
        var marginTop = 0
        var marginBottom = gap

        if (floating && root.width > root.height) {
            val leftSpace = kbLeft.coerceAtLeast(0)
            val rightSpace = (root.width - kbRight).coerceAtLeast(0)
            val useLeft = leftSpace >= rightSpace
            val room = maxOf(leftSpace, rightSpace)
                .coerceAtMost((root.width * SHEET_MAX_SIDE_PERCENT).toInt())
            val sideWidth = room - sideGap * 2
            if (sideWidth > 0) {
                gravity = (if (useLeft) Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
                width = sideWidth
                marginStart = sideGap
                marginEnd = sideGap
                marginBottom = 0
            }
        }
        if (floating && (gravity and (Gravity.START or Gravity.END)) == 0) {
            marginBottom = (root.height - kbTop) + gap
        }

        // 卡片上沿不能顶出屏幕
        if ((gravity and Gravity.BOTTOM) != 0) {
            marginBottom = marginBottom.coerceAtMost(
                (root.height - card.height - minTop).coerceAtLeast(gap),
            )
        }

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

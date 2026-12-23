/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import com.osfans.trime.R
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.clip.DraftHelper
import com.osfans.trime.data.clip.FavoriteHelper
import com.osfans.trime.data.userdict.UserPhraseStore
import com.osfans.trime.databinding.ActivityClipEditBinding
import com.osfans.trime.databinding.ActivityCreateWordBinding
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
        // 标题改由页内 TextView 承载，否则它会画在透明窗口顶部、看着像掉出卡片
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        window.attributes.gravity = Gravity.BOTTOM
        // 窗口背景透明，布局的 paddingBottom 才表现为面板与键盘之间的可见空隙
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        val type = intent.getStringExtra(CLIP_TYPE)
        clipType = type
        if (type == CREATE_WORD) {
            val binding = ActivityCreateWordBinding.inflate(layoutInflater)
            wordBinding = binding
            setContentView(binding.root)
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
        inputMethodManager.showSoftInput(editText, 0)
        processIntent(intent)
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
        const val ENTITY_ID = "id"
        const val CLIP_TYPE = "clip_type"
        const val FROM_CLIPBOARD = "from_clipboard"
        const val FROM_COLLECTION = "from_collection"
        const val FROM_DRAFT = "from_draft"
        const val CREATE_WORD = "from_create_word"
    }
}

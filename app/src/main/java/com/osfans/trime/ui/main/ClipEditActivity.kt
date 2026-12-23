/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import com.osfans.trime.R
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.clip.DraftHelper
import com.osfans.trime.data.clip.FavoriteHelper
import com.osfans.trime.data.userdict.UserPhraseStore
import com.osfans.trime.databinding.ActivityClipEditBinding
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
    private lateinit var binding: ActivityClipEditBinding
    private lateinit var editText: EditText
    private var clipType: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes.gravity = Gravity.TOP
        binding =
            ActivityClipEditBinding.inflate(layoutInflater).apply {
                editText = clipEditText
                clipEditCancel.setOnClickListener { finish() }
                clipEditOk.setOnClickListener { finishEditing() }
            }
        setContentView(binding.root)
        val type = intent.getStringExtra(CLIP_TYPE)
        clipType = type
        if (type == CREATE_WORD) {
            binding.clipEditTextCode.visibility = View.VISIBLE
            binding.clipEditText.hint = getString(R.string.create_word_word_hint)
            inputMethodManager.showSoftInput(binding.clipEditTextCode, 0)
        } else {
            inputMethodManager.showSoftInput(editText, 0)
        }
        processIntent(intent)
    }

    private fun finishEditing() {
        if (clipType == CREATE_WORD) {
            scope.launch {
                val result =
                    withContext(Dispatchers.IO) {
                        UserPhraseStore.save(
                            binding.clipEditText.text.toString(),
                            binding.clipEditTextCode.text.toString(),
                        )
                    }
                when (result) {
                    is UserPhraseStore.Result.Saved -> {
                        Toast.makeText(this@ClipEditActivity, R.string.create_word_saved, Toast.LENGTH_SHORT)
                            .show()
                        finish()
                    }
                    is UserPhraseStore.Result.Duplicated ->
                        showStatus(getString(R.string.create_word_exists_fmt, result.word))
                    is UserPhraseStore.Result.Rejected ->
                        showStatus(
                            getString(
                                when (result.reason) {
                                    UserPhraseStore.Reason.EMPTY_WORD -> R.string.create_word_empty
                                    UserPhraseStore.Reason.TOO_LONG -> R.string.create_word_too_long
                                    UserPhraseStore.Reason.BAD_CODE -> R.string.create_word_bad_code
                                },
                            ),
                        )
                    UserPhraseStore.Result.Failed -> showStatus(getString(R.string.create_word_failed))
                }
            }
            return
        }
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

    private fun showStatus(message: String) {
        binding.clipEditStatus.text = message
        binding.clipEditStatus.visibility = View.VISIBLE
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

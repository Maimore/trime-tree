/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.Toast
import com.osfans.trime.R
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.clip.DraftHelper
import com.osfans.trime.data.clip.FavoriteHelper
import com.osfans.trime.data.userdict.UserPhraseStore
import com.osfans.trime.databinding.ActivityClipEditBinding
import com.osfans.trime.databinding.ActivityCreateWordBinding
import com.osfans.trime.ui.theme.M3Colors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.systemservices.inputMethodManager
import timber.log.Timber
import java.lang.ref.WeakReference

/** 浮动对话框窗：竖屏顶部 30% 居中；横屏顶部 15%、水平居左半屏。点窗外交互即关闭。 */
class ClipEditActivity : Activity() {
    private val scope: CoroutineScope = MainScope()
    private var entityId: Int = -1
    private lateinit var editText: EditText
    private var wordBinding: ActivityCreateWordBinding? = null
    private var schemaId: String = ""
    private var rimeConnected = false
    private val rimeConnection by lazy { RimeDaemon.connect(CONNECTION_NAME).also { rimeConnected = true } }
    private var clipType: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        setFinishOnTouchOutside(true)
        applyWindowOffset()
        window.setBackgroundDrawable(M3Colors.card(this))
        val type = intent.getStringExtra(CLIP_TYPE)
        clipType = type
        if (type == CREATE_WORD) {
            title = getString(R.string.create_word)
            val binding =
                ActivityCreateWordBinding.inflate(layoutInflater).apply {
                    wordBinding = this
                    createWordDone.setOnClickListener { finishEditing() }
                    createWordContinue.setOnClickListener { submitWord(this, true) }
                }
            setContentView(binding.root)
            styleWordWindow(binding)
            binding.createWordTarget.text = getString(R.string.create_word_target_fmt, UserPhraseStore.dictName(""))
            rimeConnection.launchOnReady { rime ->
                val id = runCatching { rime.selectedSchemaId() }.getOrNull().orEmpty()
                runOnUiThread {
                    schemaId = id
                    binding.createWordTarget.text =
                        getString(R.string.create_word_target_fmt, UserPhraseStore.dictName(id))
                }
            }
            inputMethodManager.showSoftInput(binding.createWordCode, 0)
            return
        }
        val binding =
            ActivityClipEditBinding.inflate(layoutInflater).apply {
                editText = clipEditText
                clipEditCancel.setOnClickListener { finish() }
                clipEditOk.setOnClickListener { finishEditing() }
            }
        setContentView(binding.root)
        styleClipWindow(binding)
        inputMethodManager.showSoftInput(editText, 0)
        processIntent(intent)
    }

    /** 输入框描边与按钮强调色跟随动态取色，其余文字色留在资源里。 */
    private fun styleWordWindow(binding: ActivityCreateWordBinding) {
        binding.createWordCode.background = M3Colors.textField(this)
        binding.createWordText.background = M3Colors.textField(this)
        val accent = M3Colors.primary(this)
        binding.createWordContinue.setTextColor(accent)
        binding.createWordDone.setTextColor(accent)
    }

    private fun styleClipWindow(binding: ActivityClipEditBinding) {
        binding.clipEditText.background = M3Colors.textField(this)
        val accent = M3Colors.primary(this)
        binding.clipEditCancel.setTextColor(accent)
        binding.clipEditOk.setTextColor(accent)
    }

    private fun applyWindowOffset() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val metrics = resources.displayMetrics
        val attrs = window.attributes
        attrs.gravity = Gravity.TOP
        attrs.y = (metrics.heightPixels * if (landscape) LANDSCAPE_TOP_RATIO else PORTRAIT_TOP_RATIO).toInt()
        attrs.x = if (landscape) (metrics.widthPixels * LANDSCAPE_X_RATIO).toInt() else 0
        window.attributes = attrs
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

    private fun submitWord(
        binding: ActivityCreateWordBinding,
        continueAfter: Boolean = false,
    ) {
        val word = binding.createWordText.text.toString()
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    UserPhraseStore.save(
                        word,
                        binding.createWordCode.text.toString(),
                        schemaId,
                    )
                }
            when (result) {
                is UserPhraseStore.Result.Saved -> {
                    if (!continueAfter) {
                        // 词库名已在窗口的“写入 xxx”行常驻显示，toast 只留结论，避免被系统截断
                        Toast.makeText(
                            this@ClipEditActivity,
                            R.string.create_word_saved,
                            Toast.LENGTH_SHORT,
                        ).show()
                        finish()
                        return@launch
                    }
                    Toast.makeText(
                        this@ClipEditActivity,
                        getString(R.string.create_word_added_fmt, word),
                        Toast.LENGTH_SHORT,
                    ).show()
                    binding.createWordText.setText("")
                    binding.createWordCode.setText("")
                    binding.createWordStatus.visibility = View.INVISIBLE
                    binding.createWordCode.requestFocus()
                    inputMethodManager.showSoftInput(binding.createWordCode, 0)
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

    /** 关窗时先收键盘，让窗口与键盘同一次动画消失，避免关窗后键盘回弹 */
    override fun finish() {
        inputMethodManager.hideSoftInputFromWindow(window?.decorView?.windowToken, 0)
        super.finish()
    }

    override fun onStop() {
        super.onStop()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (rimeConnected) RimeDaemon.disconnect(CONNECTION_NAME)
        current?.let { if (it.get() === this) current = null }
        scope.cancel()
    }

    companion object {
        const val ENTITY_ID = "id"
        const val CLIP_TYPE = "clip_type"
        const val FROM_CLIPBOARD = "from_clipboard"
        const val FROM_COLLECTION = "from_collection"
        const val FROM_DRAFT = "from_draft"
        const val CREATE_WORD = "from_create_word"
        const val CONNECTION_NAME = "clip-edit"

        private var current: WeakReference<ClipEditActivity>? = null

        /** 编辑/造词窗是否仍在屏幕上，供 IME 判断是否为瞬时失焦 */
        @JvmStatic
        fun isShowing(): Boolean {
            val activity = current?.get() ?: return false
            return !activity.isFinishing && !activity.isDestroyed
        }

        /** IME 收到返回键时优先关掉当前编辑窗，返回 true 表示已消费 */
        @JvmStatic
        fun finishCurrent(): Boolean {
            val activity = current?.get() ?: return false
            if (activity.isFinishing) return false
            activity.finish()
            return true
        }

        /** 竖屏：屏高 24%，上移让底边与键盘顶留出间隙（造词/编辑窗变高后 30% 会压到键盘） */
        private const val PORTRAIT_TOP_RATIO = 0.24f

        /** 横屏：屏高 12%，偏上不压键盘 */
        private const val LANDSCAPE_TOP_RATIO = 0.12f

        /** 横屏：水平居中于左半屏，相对居中基线左移 25% 屏宽（2340 下 585px） */
        private const val LANDSCAPE_X_RATIO = -0.25f
    }
}

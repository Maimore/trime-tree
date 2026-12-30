/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.map
import com.osfans.trime.R
import com.osfans.trime.ui.theme.M3Colors
import com.osfans.trime.data.clip.ClipboardHelper
import com.osfans.trime.data.clip.DraftHelper
import com.osfans.trime.data.clip.FavoriteHelper
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.FloatingUiScale
import com.osfans.trime.ime.core.InputTabLayout
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.page.InputBarSpec
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import com.osfans.trime.ui.main.ClipEditActivity
import com.osfans.trime.util.AppUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.views.recyclerview.verticalLayoutManager

class ClipboardPage(di: DI, private val initialTab: Int = 0) : InputPage(di) {
    companion object {
        const val TAB_CLIPBOARD = 0
        const val TAB_FAVORITE = 1
        const val TAB_DRAFT = 2
        const val TAB_COUNT = 3
    }

    override val route: InputRoute
        get() = InputRoute.Clipboard(initialTab)

    private val service: TrimeInputMethodService by instance()
    private val navigator: InputNavigator by instance()
    private val scope: ThemeScope by instance()
    private val theme: Theme get() = scope.theme

    // 与编辑/造词窗同一个对话框主题，卡片底色、按钮色才一致
    private val themedDialogContext: Context
        get() = ContextThemeWrapper(context, R.style.Theme_DialogTheme)

    private lateinit var clipboardLayout: ClipboardLayout
    private lateinit var clipboardPagesAdapter: ClipboardPagesAdapter
    private var everShown = false

    private val prefs = AppPrefs.defaultInstance().clipboard
    private val clipboardReturnAfterPaste by prefs.clipboardReturnAfterPaste
    private val clipboardMaskSensitive by prefs.clipboardMaskSensitive

    private val clipboardEntitiesPager by lazy {
        Pager(PagingConfig(pageSize = 16)) { ClipboardHelper.allEntities() }
    }
    private val draftEntitiesPager by lazy {
        Pager(PagingConfig(pageSize = 16)) { DraftHelper.allEntities() }
    }
    private val favoriteEntitiesPager by lazy {
        Pager(PagingConfig(pageSize = 16)) { FavoriteHelper.allEntities() }
    }
    private var clipboardEntitiesSubmitJob: Job? = null
    private var favoriteEntitiesSubmitJob: Job? = null
    private var draftEntitiesSubmitJob: Job? = null

    private val clipboardEntitiesAdapter by lazy {
        object : ClipboardAdapter(scope, clipboardMaskSensitive) {
            override fun onPaste(item: ClipboardItem) {
                service.commitText(item.text)
                if (clipboardReturnAfterPaste) {
                    navigator.resetTo(InputRoute.Keyboard)
                }
            }

            override fun onPin(id: Int) {
                service.lifecycleScope.launch { ClipboardHelper.pin(id) }
            }

            override fun onUnpin(id: Int) {
                service.lifecycleScope.launch { ClipboardHelper.unpin(id) }
            }

            override fun onEdit(id: Int) {
                AppUtils.launchClipEdit(context, id, ClipEditActivity.FROM_CLIPBOARD)
            }

            override fun onShare(item: ClipboardItem) {
                launchTextSharing(item.text)
            }

            override fun onSegment(item: ClipboardItem) {
                navigator.open(InputRoute.Segments(item.text, item.mask))
            }

            override fun onFavorite(item: ClipboardItem) {
                FavoriteHelper.addNewEntity(item.text)
            }

            override fun onDelete(id: Int) {
                service.lifecycleScope.launch { ClipboardHelper.delete(id) }
            }

            override val enableClipActions: Boolean = true
        }
    }

    private val draftEntitiesAdapter by lazy {
        object : DraftAdapter(scope) {
            override fun onPaste(item: ClipboardItem) {
                service.commitText(item.text)
                if (clipboardReturnAfterPaste) {
                    navigator.resetTo(InputRoute.Keyboard)
                }
            }

            override fun onEdit(item: ClipboardItem) {
                AppUtils.launchClipEdit(context, item.id, ClipEditActivity.FROM_DRAFT)
            }

            override fun onShare(item: ClipboardItem) {
                launchTextSharing(item.text)
            }

            override fun onSegment(item: ClipboardItem) {
                navigator.open(InputRoute.Segments(item.text, item.mask))
            }

            override fun onFavorite(item: ClipboardItem) {
                // 收进收藏后草稿就没必要留一份了。
                FavoriteHelper.addNewEntity(item.text)
                service.lifecycleScope.launch { DraftHelper.delete(item.id) }
            }

            override fun onDelete(id: Int) {
                service.lifecycleScope.launch { DraftHelper.delete(id) }
            }
        }
    }

    private val favoriteEntitiesAdapter by lazy {
        object : ClipboardAdapter(scope, false) {
            override fun onPaste(item: ClipboardItem) {
                service.commitText(item.text)
                if (clipboardReturnAfterPaste) {
                    navigator.resetTo(InputRoute.Keyboard)
                }
            }

            override fun onEdit(id: Int) {
                AppUtils.launchClipEdit(context, id, ClipEditActivity.FROM_COLLECTION)
            }

            override fun onShare(item: ClipboardItem) {
                launchTextSharing(item.text)
            }

            override fun onSegment(item: ClipboardItem) {
                navigator.open(InputRoute.Segments(item.text, item.mask))
            }

            override fun onDelete(id: Int) {
                service.lifecycleScope.launch { FavoriteHelper.delete(id) }
            }

            override val enableClipActions: Boolean = false
        }
    }

    private val clipboardPage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = verticalLayoutManager()
                adapter = clipboardEntitiesAdapter
            }
        }
    }

    private val favoritePage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = verticalLayoutManager()
                adapter = favoriteEntitiesAdapter
            }
        }
    }

    private val draftPage by lazy {
        ClipboardPageUi(context).apply {
            recyclerView.apply {
                layoutManager = verticalLayoutManager()
                adapter = draftEntitiesAdapter
            }
        }
    }

    override fun contentView() = ClipboardLayout(context, scope).apply {
        clipboardLayout = this
        clipboardPagesAdapter = object : ClipboardPagesAdapter() {
            override fun getItemCount(): Int = TAB_COUNT
            override fun onCreatePage(position: Int): ClipboardPageUi = when (position) {
                TAB_CLIPBOARD -> clipboardPage
                TAB_FAVORITE -> favoritePage
                else -> draftPage
            }
        }
        viewPager.apply {
            adapter = clipboardPagesAdapter
        }
        titleUi.apply {
            tabLayout.onConfigureTab(viewPager) { tabUi, position ->
                configureTab(tabUi, position)
            }
            deleteAllButton.setOnClickListener {
                when (viewPager.currentItem) {
                    TAB_CLIPBOARD -> promptDeleteAll {
                        ClipboardHelper.deleteAll(ClipboardHelper.haveUnpinned())
                    }

                    TAB_FAVORITE -> promptDeleteAll { FavoriteHelper.deleteAll() }

                    else -> promptDeleteAll { DraftHelper.deleteAll() }
                }
            }
        }
    }

    private fun launchTextSharing(text: String) {
        val target = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(target, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        service.startActivity(chooser)
    }

    /** 与编辑/造词窗同一张卡片：布局里定 36dp 留白，不走对话框自己的宽度计算，第一帧即最终宽度。 */
    private fun promptDeleteAll(action: suspend () -> Unit) {
        val ctx = themedDialogContext
        val view = LayoutInflater.from(ctx).inflate(R.layout.dialog_confirm, null)
        view.findViewById<TextView>(R.id.confirm_message).setText(R.string.ask_to_delete_all)
        view.findViewById<View>(R.id.confirm_card).background = M3Colors.card(ctx)
        val accent = M3Colors.primary(ctx)
        view.findViewById<Button>(R.id.confirm_cancel).setTextColor(accent)
        view.findViewById<Button>(R.id.confirm_ok).setTextColor(accent)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        view.findViewById<Button>(R.id.confirm_cancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<Button>(R.id.confirm_ok).setOnClickListener {
            dialog.dismiss()
            service.lifecycleScope.launch {
                action()
            }
        }
        service.showDialog(dialog)
    }

    private fun configureTab(
        tabUi: InputTabLayout.TabUi,
        position: Int,
    ) {
        val label =
            when (position) {
                TAB_CLIPBOARD -> R.string.clipboard
                TAB_FAVORITE -> R.string.collection
                else -> R.string.draft_title
            }
        tabUi.label.apply {
            setText(label)
            // 这里的标题在输入栏里，不随页面内容缩放，得自己乘系数；
            // 停靠时系数是 1.0，就是主题原值，不会再比别处小一圈。
            textSize = theme.style.candidateTextSize * FloatingUiScale.factor
            setTypeface(theme.fonts.candidate, Typeface.BOLD)
        }
        tabUi.setColor(scope.colors.keyTextColor)
    }

    override fun onFloatingScaleChanged(scale: Float) {
        if (!everShown) return
        clipboardLayout.titleUi.tabLayout.reconfigureTabs { tabUi, position ->
            configureTab(tabUi, position)
        }
    }

    override fun onShown() {
        // The initial tab applies once: coming back from another page keeps the
        // tab the user switched to, since the page instance is still cached.
        if (!everShown) {
            everShown = true
            clipboardLayout.viewPager.setCurrentItem(initialTab.coerceIn(0, TAB_COUNT - 1), false)
        }
        clipboardEntitiesSubmitJob = service.lifecycleScope.launch {
            clipboardEntitiesPager.flow
                .map { pagingData -> pagingData.map { it.toClipboardItem() } }
                .collect {
                    clipboardEntitiesAdapter.submitData(it)
                }
        }
        draftEntitiesSubmitJob =
            service.lifecycleScope.launch {
                draftEntitiesPager.flow
                    .map { pagingData -> pagingData.map { it.toClipboardItem() } }
                    .collect {
                        draftEntitiesAdapter.submitData(it)
                    }
            }
        favoriteEntitiesSubmitJob = service.lifecycleScope.launch {
            favoriteEntitiesPager.flow
                .map { pagingData -> pagingData.map { it.toClipboardItem() } }
                .collect {
                    favoriteEntitiesAdapter.submitData(it)
                }
        }
    }

    override fun onHidden() {
        clipboardEntitiesAdapter.dismissPopupMenu()
        draftEntitiesAdapter.dismissPopupMenu()
        favoriteEntitiesAdapter.dismissPopupMenu()
        clipboardEntitiesSubmitJob?.cancel()
        draftEntitiesSubmitJob?.cancel()
        favoriteEntitiesSubmitJob?.cancel()
    }

    override fun refreshColors() {
        if (!everShown) return
        clipboardLayout.titleUi.deleteAllButton.refreshColors()
        clipboardLayout.titleUi.tabLayout.reconfigureTabs { tabUi, position ->
            configureTab(tabUi, position)
        }
        draftEntitiesAdapter.refreshColors()
        clipboardEntitiesAdapter.refreshColors()
        favoriteEntitiesAdapter.refreshColors()
    }

    override fun barSpec(): InputBarSpec = InputBarSpec(external = clipboardLayout.titleUi.root)
}

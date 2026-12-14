/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.os.Build
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.util.DeviceUtils
import com.osfans.trime.util.item
import splitties.resources.styledColor

/**
 * 收藏夹页顶部的草稿行。和剪贴板条目共用 [ClipboardEntityUi] 与同一套长按菜单，
 * 只是动作落在草稿表上（不涉及固定/敏感标记）。
 */
abstract class DraftAdapter(
    private val scope: ThemeScope,
) : PagingDataAdapter<ClipboardItem, DraftAdapter.ViewHolder>(diffCallback) {
    companion object {
        private val diffCallback =
            object : DiffUtil.ItemCallback<ClipboardItem>() {
                override fun areItemsTheSame(
                    oldItem: ClipboardItem,
                    newItem: ClipboardItem,
                ): Boolean = oldItem.id == newItem.id

                override fun areContentsTheSame(
                    oldItem: ClipboardItem,
                    newItem: ClipboardItem,
                ): Boolean = oldItem == newItem
            }
    }

    private var popupMenu: PopupMenu? = null

    class ViewHolder(
        val ui: ClipboardEntityUi,
    ) : RecyclerView.ViewHolder(ui.root)

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder = ViewHolder(ClipboardEntityUi(parent.context, scope))

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) {
        val item = getItem(position) ?: return
        with(holder.ui) {
            refreshColors()
            setEntity(item.text, false)
            root.setOnClickListener { onPaste(item) }
            root.setOnLongClickListener {
                val popup = PopupMenu(ctx, it)
                val menu = popup.menu
                val iconTint = ctx.styledColor(android.R.attr.colorControlNormal)
                menu.item(R.string.edit, R.drawable.ic_baseline_edit_24, iconTint) { onEdit(item) }
                menu.item(R.string.share, R.drawable.ic_baseline_share_24, iconTint) { onShare(item) }
                menu.item(R.string.word_segment, R.drawable.ic_baseline_view_comfy_24, iconTint) {
                    onSegment(item)
                }
                menu.item(R.string.collect, R.drawable.ic_baseline_star_24, iconTint) { onFavorite(item) }
                menu.item(R.string.delete, R.drawable.ic_baseline_delete_24, iconTint) { onDelete(item.id) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !DeviceUtils.isSamsungOneUI) {
                    popup.setForceShowIcon(true)
                }
                popup.setOnDismissListener { p ->
                    if (p === popupMenu) popupMenu = null
                }
                popupMenu?.dismiss()
                popupMenu = popup
                popup.show()
                true
            }
        }
    }

    abstract fun onPaste(item: ClipboardItem)

    abstract fun onEdit(item: ClipboardItem)

    abstract fun onShare(item: ClipboardItem)

    abstract fun onSegment(item: ClipboardItem)

    abstract fun onFavorite(item: ClipboardItem)

    abstract fun onDelete(id: Int)

    fun dismissPopupMenu() {
        popupMenu?.dismiss()
        popupMenu = null
    }

    fun refreshColors() {
        notifyDataSetChanged()
    }
}

/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.view.ViewGroup
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.CandidateActionPopup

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

    private var popupMenu: CandidateActionPopup? = null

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
                val actions = buildList {
                    add(
                        CandidateActionPopup.Action(
                            R.string.edit,
                            R.drawable.ic_baseline_edit_24,
                        ) { onEdit(item) },
                    )
                    add(
                        CandidateActionPopup.Action(
                            R.string.share,
                            R.drawable.ic_baseline_share_24,
                        ) { onShare(item) },
                    )
                    add(
                        CandidateActionPopup.Action(
                            R.string.word_segment,
                            R.drawable.ic_baseline_view_comfy_24,
                        ) { onSegment(item) },
                    )
                    add(
                        CandidateActionPopup.Action(
                            R.string.collect,
                            R.drawable.ic_baseline_star_24,
                        ) { onFavorite(item) },
                    )
                    add(
                        CandidateActionPopup.Action(
                            R.string.delete,
                            R.drawable.ic_baseline_delete_24,
                        ) { onDelete(item.id) },
                    )
                }
                // 与剪贴板条目同一套自绘弹层，贴条目下方弹。
                val popup = CandidateActionPopup(ctx, it, emptyList(), actions, preferBelow = true)
                popupMenu?.dismiss()
                popupMenu = popup
                popup.onDismiss = { if (popupMenu === popup) popupMenu = null }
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

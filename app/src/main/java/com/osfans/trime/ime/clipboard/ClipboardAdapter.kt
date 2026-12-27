/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.clipboard

import android.view.ViewGroup
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.osfans.trime.R
import com.osfans.trime.data.clip.ClipboardEntity
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.CandidateActionPopup
import kotlin.math.min

abstract class ClipboardAdapter(
    private val scope: ThemeScope,
    private val maskSensitive: Boolean,
) : PagingDataAdapter<ClipboardItem, ClipboardAdapter.ViewHolder>(diffCallback) {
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

        private fun excerptText(
            str: String,
            mask: Boolean,
            lines: Int = 4,
            chars: Int = 128,
        ): String = buildString {
            val length = str.length
            var lineBreak = -1
            for (i in 1..lines) {
                val start = lineBreak + 1 // skip previous '\n'
                val excerptEnd = min(start + chars, length)
                lineBreak = str.indexOf('\n', start)
                if (lineBreak < 0) {
                    // no line breaks remaining, substring to end of text
                    if (mask) {
                        append(ClipboardEntity.BULLET.repeat(excerptEnd - start))
                    } else {
                        append(str.substring(start, excerptEnd))
                    }
                    break
                } else {
                    val end = min(excerptEnd, lineBreak)
                    // append one line exactly
                    if (mask) {
                        append(ClipboardEntity.BULLET.repeat(end - start))
                    } else {
                        appendLine(str.substring(start, end))
                    }
                }
            }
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
            setEntity(excerptText(item.text, item.mask && maskSensitive), item.pinned)
            root.setOnClickListener {
                onPaste(item)
            }
            root.setOnLongClickListener {
                val actions = buildList {
                    add(
                        CandidateActionPopup.Action(
                            R.string.edit,
                            R.drawable.ic_baseline_edit_24,
                        ) { onEdit(item.id) },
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
                    if (enableClipActions) {
                        // 收藏里存的是纯文本，敏感内容不能进去
                        if (!item.mask) {
                            add(
                                CandidateActionPopup.Action(
                                    R.string.collect,
                                    R.drawable.ic_baseline_star_24,
                                ) { onFavorite(item) },
                            )
                        }
                        if (item.pinned) {
                            add(
                                CandidateActionPopup.Action(
                                    R.string.simple_key_unpin,
                                    R.drawable.ic_outline_push_pin_24,
                                ) { onUnpin(item.id) },
                            )
                        } else {
                            add(
                                CandidateActionPopup.Action(
                                    R.string.simple_key_pin,
                                    R.drawable.ic_baseline_push_pin_24,
                                ) { onPin(item.id) },
                            )
                        }
                    }
                    add(
                        CandidateActionPopup.Action(
                            R.string.delete,
                            R.drawable.ic_baseline_delete_24,
                        ) { onDelete(item.id) },
                    )
                }
                // 自绘弹层，和候选长按同一套卡片；贴条目下方弹。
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

    open fun onPin(id: Int) {}

    open fun onUnpin(id: Int) {}

    abstract fun onEdit(id: Int)

    abstract fun onShare(item: ClipboardItem)

    abstract fun onSegment(item: ClipboardItem)

    open fun onFavorite(item: ClipboardItem) {}

    abstract fun onDelete(id: Int)

    abstract val enableClipActions: Boolean

    fun dismissPopupMenu() {
        popupMenu?.dismiss()
        popupMenu = null
    }

    /** Re-colors the visible rows after a scheme switch; rows re-apply colors on bind. */
    fun refreshColors() {
        notifyDataSetChanged()
    }
}

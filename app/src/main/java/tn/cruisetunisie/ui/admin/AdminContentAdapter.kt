package tn.cruisetunisie.ui.admin

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import tn.cruisetunisie.R
import tn.cruisetunisie.core.AdminLogic
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.databinding.ItemAdminContentBinding
import tn.cruisetunisie.databinding.ItemAdminSectionBinding

/** « Contenus » tab: section headers + moderated posts/events, each with one restore action. */
class AdminContentAdapter(
    private val onOpen: (ContentRow) -> Unit,
    private val onAction: (ContentRow) -> Unit,
) : ListAdapter<ContentRow, RecyclerView.ViewHolder>(Diff) {

    private class HeaderHolder(val binding: ItemAdminSectionBinding) : RecyclerView.ViewHolder(binding.root)
    private class ItemHolder(val binding: ItemAdminContentBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int =
        if (getItem(position) is ContentRow.Header) TYPE_HEADER else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) HeaderHolder(ItemAdminSectionBinding.inflate(inflater, parent, false))
        else ItemHolder(ItemAdminContentBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        when (holder) {
            is HeaderHolder -> bindHeader(holder.binding, row as ContentRow.Header)
            is ItemHolder -> bindItem(holder, row)
        }
    }

    private fun bindHeader(b: ItemAdminSectionBinding, row: ContentRow.Header) {
        b.sectionTitle.setText(row.titleRes)
        val (ghost, digits) = AdminLogic.readoutDigits(row.count, width = 2)
        b.sectionCount.text = ghost + digits
    }

    private fun bindItem(holder: ItemHolder, row: ContentRow) {
        val b = holder.binding
        val ctx = b.root.context
        when (row) {
            is ContentRow.HiddenPost, is ContentRow.PinnedPost -> {
                val post = if (row is ContentRow.HiddenPost) row.post else (row as ContentRow.PinnedPost).post
                b.contentTitle.text = post.text.trim()
                b.contentMeta.text = ctx.getString(
                    R.string.admin_content_post_meta,
                    post.authorName,
                    DateFormats.formatDate(post.createdAt),
                )
                b.contentAction.setText(
                    if (row is ContentRow.HiddenPost) R.string.admin_content_show else R.string.admin_content_unpin,
                )
            }
            is ContentRow.HiddenEvent -> {
                b.contentTitle.text = row.event.title
                b.contentMeta.text = ctx.getString(
                    R.string.admin_content_event_meta,
                    row.event.organizerName,
                    DateFormats.formatDateTime(row.event.startAt),
                )
                b.contentAction.setText(R.string.admin_content_show)
            }
            is ContentRow.Header -> Unit
        }
        b.root.setOnClickListener { currentRow(holder)?.let(onOpen) }
        b.contentAction.setOnClickListener { currentRow(holder)?.let(onAction) }
    }

    private fun currentRow(holder: RecyclerView.ViewHolder): ContentRow? {
        val pos = holder.bindingAdapterPosition
        return if (pos == RecyclerView.NO_POSITION) null else getItem(pos)
    }

    private object Diff : DiffUtil.ItemCallback<ContentRow>() {
        override fun areItemsTheSame(oldItem: ContentRow, newItem: ContentRow): Boolean = oldItem.key == newItem.key
        override fun areContentsTheSame(oldItem: ContentRow, newItem: ContentRow): Boolean = oldItem == newItem
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ITEM = 1
    }
}

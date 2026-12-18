package tn.cruisetunisie.ui.forum.detail

import android.view.View
import androidx.core.view.isVisible
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.databinding.ItemCommentBinding

/** One comment row with the actions the current user may take on it. */
data class CommentRow(val comment: CommentEntity, val actions: PostDetailLogic.CommentActions)

/**
 * Comments of a post, built on the shared [GenericListAdapter]. The overflow button (and a long press)
 * opens the comment menu only when there is something to do (report someone else's, delete mine / as admin).
 */
object CommentAdapter {

    fun create(
        agoText: (createdAt: Long) -> String,
        onMore: (anchor: View, row: CommentRow) -> Unit,
    ): GenericListAdapter<CommentRow, ItemCommentBinding> = GenericListAdapter(
        inflate = ItemCommentBinding::inflate,
        sameItem = { a, b -> a.comment.id == b.comment.id },
        bind = { b, row, _ ->
            val c = row.comment
            b.commentInitial.text = PostDetailLogic.initialOf(c.authorName)
            b.commentAuthor.text = c.authorName
            b.commentAgo.text = agoText(c.createdAt)
            b.commentText.text = c.text
            val hasActions = row.actions.hasAny
            b.commentMore.isVisible = hasActions
            b.commentMore.setOnClickListener { v -> onMore(v, row) }
            if (hasActions) {
                b.root.setOnLongClickListener { onMore(b.commentMore, row); true }
            } else {
                b.root.setOnLongClickListener(null)
                b.root.isLongClickable = false
            }
        },
    )
}

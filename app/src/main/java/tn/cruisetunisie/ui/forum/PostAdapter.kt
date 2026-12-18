package tn.cruisetunisie.ui.forum

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import androidx.core.view.isVisible
import coil3.load
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import coil3.video.videoFrameMillis
import com.google.android.material.color.MaterialColors
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.R
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.data.local.entities.MediaType
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.databinding.ItemPostBinding

/**
 * One card of the forum feed: the post plus what the viewer may do with it.
 * [ago] is computed by the ViewModel from a clock that ticks every minute, so "il y a X min" stays fresh
 * and DiffUtil rebinds only the cards whose text changed.
 */
data class PostRow(
    val post: PostEntity,
    val ago: DateFormats.Ago,
    val isMine: Boolean,
    val isAdmin: Boolean,
)

/** Card callbacks; the whole card opens the detail screen. */
interface PostActions {
    fun onOpen(post: PostEntity)
    fun onLike(post: PostEntity)
    fun onMore(anchor: View, row: PostRow)
}

/** Adapter of post cards (DiffUtil on the post id, contents compared with equals). */
fun postAdapter(actions: PostActions): GenericListAdapter<PostRow, ItemPostBinding> =
    GenericListAdapter(
        inflate = ItemPostBinding::inflate,
        sameItem = { a, b -> a.post.id == b.post.id },
        bind = { b, row, _ -> PostCardBinder.bind(b, row, actions) },
        onClick = { actions.onOpen(it.post) },
    )

/** Binds a post card (DESIGN: flat card, quiet meta, red only for the "Épinglé" marker and my like). */
object PostCardBinder {

    private const val HIDDEN_ALPHA = 0.55f
    private const val VIDEO_FRAME_MS = 1_000L

    fun bind(b: ItemPostBinding, row: PostRow, actions: PostActions) {
        val post = row.post
        val ctx = b.root.context
        val name = post.authorName.ifBlank { ctx.getString(R.string.forum_title) }

        b.avatarInitial.text = monogram(post.authorName)
        b.avatar.contentDescription = ctx.getString(R.string.forum_avatar_description, name)
        b.authorName.text = name
        b.postAgo.text = agoText(ctx, row.ago)
        b.pinnedLabel.isVisible = post.pinned
        b.hiddenLabel.isVisible = post.hidden
        b.root.alpha = if (post.hidden) HIDDEN_ALPHA else 1f

        b.postText.text = post.text
        b.postText.isVisible = post.text.isNotBlank()

        bindMedia(b, post, name)

        val tags = ForumLogic.tagsOf(post)
        b.tagsText.isVisible = tags.isNotEmpty()
        b.tagsText.text = tags.joinToString(separator = "   ") { ctx.getString(R.string.forum_tag_format, it) }

        bindLike(b, post)
        b.commentCount.text = post.commentCount.toString()
        b.commentButton.contentDescription =
            ctx.resources.getQuantityString(R.plurals.forum_comments_description, post.commentCount, post.commentCount)

        b.likeButton.setOnClickListener { actions.onLike(post) }
        b.commentButton.setOnClickListener { actions.onOpen(post) }
        b.mediaImage.setOnClickListener { actions.onOpen(post) }
        b.moreButton.setOnClickListener { actions.onMore(it, row) }
    }

    private fun bindMedia(b: ItemPostBinding, post: PostEntity, name: String) {
        val url = post.mediaUrl
        val ctx = b.root.context
        if (url.isNullOrBlank() || post.mediaType == null) {
            b.mediaFrame.isVisible = false
            b.mediaImage.setImageDrawable(null)
            return
        }
        b.mediaFrame.isVisible = true
        val video = post.mediaType == MediaType.VIDEO
        b.playBadge.isVisible = video
        if (video) {
            b.mediaImage.contentDescription = ctx.getString(R.string.forum_video_description, name)
            b.mediaImage.load(url) {
                decoderFactory(VideoFrameDecoder.Factory())
                videoFrameMillis(VIDEO_FRAME_MS)
                crossfade(true)
            }
        } else {
            b.mediaImage.contentDescription = ctx.getString(R.string.forum_image_description, name)
            b.mediaImage.load(url) { crossfade(true) }
        }
    }

    private fun bindLike(b: ItemPostBinding, post: PostEntity) {
        val ctx = b.root.context
        val liked = post.likedByMe
        val color = if (liked) {
            MaterialColors.getColor(b.likeIcon, androidx.appcompat.R.attr.colorPrimary)
        } else {
            MaterialColors.getColor(b.likeIcon, R.attr.colorTextSecondary)
        }
        b.likeIcon.setImageResource(if (liked) R.drawable.ic_post_like_filled else R.drawable.ic_post_like)
        b.likeIcon.imageTintList = ColorStateList.valueOf(color)
        b.likeCount.text = post.likeCount.toString()
        b.likeCount.setTextColor(color)
        val count = ctx.resources.getQuantityString(R.plurals.forum_likes_description, post.likeCount, post.likeCount)
        val action = ctx.getString(if (liked) R.string.forum_unlike else R.string.forum_like)
        b.likeButton.contentDescription = "$action, $count"
    }

    /** First letter of the author's name, uppercase in French; "?" when unknown. */
    fun monogram(name: String): String =
        name.trim().firstOrNull { it.isLetterOrDigit() }?.toString()?.uppercase(java.util.Locale.FRANCE) ?: "?"

    fun agoText(ctx: Context, ago: DateFormats.Ago): String {
        val res = ctx.resources
        return when (ago) {
            DateFormats.Ago.JustNow -> ctx.getString(R.string.forum_ago_just_now)
            is DateFormats.Ago.Minutes -> res.getQuantityString(R.plurals.forum_ago_minutes, ago.n, ago.n)
            is DateFormats.Ago.Hours -> res.getQuantityString(R.plurals.forum_ago_hours, ago.n, ago.n)
            is DateFormats.Ago.Days -> res.getQuantityString(R.plurals.forum_ago_days, ago.n, ago.n)
        }
    }
}

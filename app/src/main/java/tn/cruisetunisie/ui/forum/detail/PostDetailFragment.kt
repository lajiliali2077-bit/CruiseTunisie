package tn.cruisetunisie.ui.forum.detail

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import coil3.load
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.combine
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.data.local.entities.MediaType
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.databinding.FragmentPostDetailBinding
import tn.cruisetunisie.ui.common.ReportSheet

/**
 * Post detail (SPEC §5.6): author, full text, photo or Media3 video, tags, like, comments and a comment
 * composer. Overflow: report (others), delete (author or admin), pin / hide (admin). Comments: report others',
 * delete my own (or any as admin). Banned users read only.
 */
class PostDetailFragment : BaseFragment<FragmentPostDetailBinding>(FragmentPostDetailBinding::inflate) {

    private val args: PostDetailFragmentArgs by navArgs()

    private val viewModel: PostDetailViewModel by viewModels {
        PostDetailViewModel.Factory(container, args.postId)
    }

    private var commentAdapter = createCommentAdapter()
    private var video: VideoPlayerHolder? = null
    private var lastVideoError = false
    private var renderedImageUrl: String? = null
    private var renderedTags: List<String>? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        renderedImageUrl = null
        renderedTags = null
        lastVideoError = false
        commentAdapter = createCommentAdapter()
        video = VideoPlayerHolder(requireContext(), binding.playerView, ::renderVideo)

        with(binding) {
            postToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            postToolbar.setOnMenuItemClickListener { item -> onMenuItem(item.itemId) }
            commentsList.adapter = commentAdapter
            likeButton.setOnClickListener { viewModel.toggleLike() }
            playPauseButton.setOnClickListener { video?.togglePlay() }
            playerView.setOnClickListener { video?.togglePlay() }
            muteButton.setOnClickListener { video?.toggleMute() }
            commentInput.doAfterTextChanged { text ->
                val length = text?.length ?: 0
                // The counter only appears near the limit, to keep the composer quiet.
                commentInputLayout.isCounterEnabled = length > ForumLogic.COMMENT_MAX * COUNTER_THRESHOLD_PERCENT / 100
                commentInputLayout.counterMaxLength = ForumLogic.COMMENT_MAX
                renderSendButton(viewModel.busy.value)
            }
            sendCommentButton.setOnClickListener {
                viewModel.sendComment(commentInput.text?.toString().orEmpty())
            }
        }
        renderVideo(VideoPlayerHolder.State())
        renderSendButton(false)

        combine(viewModel.ui, viewModel.busy) { ui, busy -> ui to busy }
            .collectWithLifecycle { (ui, busy) -> render(ui, busy) }
        viewModel.events.collectWithLifecycle { onEvent(it) }
    }

    override fun onStart() {
        super.onStart()
        video?.start()
    }

    override fun onPause() {
        video?.pause()
        super.onPause()
    }

    override fun onStop() {
        video?.release()
        super.onStop()
    }

    override fun onDestroyView() {
        video?.release()
        video = null
        binding.commentsList.adapter = null
        super.onDestroyView()
    }

    /** Status bar on top; navigation bar and keyboard under the comment composer. */
    override fun applyInsets(root: View) {
        val top = root.paddingTop
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(v.paddingLeft, top + bars.top, v.paddingRight, bottom + bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    // --- Rendering -------------------------------------------------------------------------------

    private fun render(ui: PostDetailViewModel.DetailUi, busy: Boolean): Unit = with(binding) {
        val post = ui.post
        postLoading.isVisible = !ui.loaded
        notFoundText.isVisible = ui.loaded && post == null
        postScroll.isVisible = post != null
        renderMenu(ui.actions)

        val canWrite = ui.session != null && !ui.banned
        composer.isVisible = post != null && canWrite
        composerDivider.isVisible = post != null
        composerLocked.isVisible = post != null && ui.banned
        renderSendButton(busy)

        if (post == null) {
            video?.release()
            return@with
        }

        hiddenBanner.isVisible = post.hidden
        pinnedLabel.isVisible = post.pinned
        authorName.text = post.authorName
        postDate.text = getString(R.string.post_detail_published_on, DateFormats.formatDateTime(post.createdAt))
        renderAvatar(post.authorName, ui.authorAvatarUrl)
        postText.text = post.text
        postText.isVisible = post.text.isNotBlank()
        renderMedia(post)
        renderTags(ForumLogic.tagsOf(post))
        renderLike(post, busy, canWrite)

        commentCount.text = resources.getQuantityString(R.plurals.post_detail_comment_count, post.commentCount, post.commentCount)
        commentCount.isVisible = post.commentCount > 0
        commentsEmpty.isVisible = ui.comments.isEmpty()
        commentAdapter.submitList(ui.comments)
    }

    private fun renderAvatar(name: String, avatarUrl: String?) = with(binding) {
        if (avatarUrl.isNullOrBlank()) {
            authorAvatar.setImageDrawable(null)
            authorInitial.isVisible = true
            authorInitial.text = PostDetailLogic.initialOf(name)
        } else {
            authorInitial.isVisible = false
            authorAvatar.load(avatarUrl)
        }
    }

    private fun renderMedia(post: PostEntity) = with(binding) {
        val url = post.mediaUrl?.takeIf { it.isNotBlank() }
        val isImage = url != null && post.mediaType != MediaType.VIDEO
        val isVideo = url != null && post.mediaType == MediaType.VIDEO
        postImage.isVisible = isImage
        videoCard.isVisible = isVideo
        if (isImage && url != renderedImageUrl) {
            renderedImageUrl = url
            postImage.load(url)
        }
        if (isVideo && url != null) video?.setUrl(url)
        if (!isVideo) video?.release()
    }

    /** Tags as quiet « #sortie » text, no coloured chips. */
    private fun renderTags(tags: List<String>) = with(binding) {
        tagGroup.isVisible = tags.isNotEmpty()
        if (tags == renderedTags) return@with
        renderedTags = tags
        tagGroup.removeAllViews()
        val color = MaterialColors.getColor(tagGroup, R.attr.colorTextSecondary)
        tags.forEach { tag ->
            val view = TextView(requireContext()).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Cruise_Label)
                setTextColor(color)
                text = getString(R.string.post_detail_tag, tag)
            }
            tagGroup.addView(view)
        }
    }

    private fun renderLike(post: PostEntity, busy: Boolean, canWrite: Boolean) = with(binding) {
        likeButton.setText(if (post.likedByMe) R.string.post_detail_liked else R.string.post_detail_like)
        likeButton.contentDescription = getString(
            if (post.likedByMe) R.string.post_detail_unlike_description else R.string.post_detail_like_description,
        )
        val colorAttr = if (post.likedByMe) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurface
        likeButton.setTextColor(ColorStateList.valueOf(MaterialColors.getColor(likeButton, colorAttr)))
        likeButton.isEnabled = canWrite && !busy
        likeCount.text = if (post.likeCount > 0) {
            resources.getQuantityString(R.plurals.post_detail_like_count, post.likeCount, post.likeCount)
        } else {
            getString(R.string.post_detail_no_likes)
        }
    }

    private fun renderSendButton(busy: Boolean) = with(binding) {
        val enabled = !busy && !commentInput.text.isNullOrBlank()
        sendCommentButton.isEnabled = enabled
        sendCommentButton.alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    private fun renderVideo(state: VideoPlayerHolder.State) {
        val b = view?.let { binding } ?: return
        b.videoBuffering.isVisible = state.buffering
        b.playPauseButton.isVisible = !state.error
        b.playPauseButton.setImageResource(if (state.playing) R.drawable.ic_chat_pause else R.drawable.ic_chat_play)
        b.playPauseButton.contentDescription = getString(
            if (state.playing) R.string.post_detail_video_pause else R.string.post_detail_video_play,
        )
        // While playing, the button fades so the picture stays visible; a tap on the video still toggles.
        b.playPauseButton.alpha = if (state.playing) PLAYING_BUTTON_ALPHA else 1f
        b.muteButton.setText(if (state.muted) R.string.post_detail_video_unmute else R.string.post_detail_video_mute)
        b.muteButton.isVisible = !state.error
        if (state.error && !lastVideoError) showMessage(R.string.post_detail_video_error)
        lastVideoError = state.error
    }

    private fun renderMenu(actions: PostDetailLogic.PostActions) {
        val menu = binding.postToolbar.menu
        menu.findItem(R.id.action_post_report)?.isVisible = actions.canReport
        menu.findItem(R.id.action_post_delete)?.isVisible = actions.canDelete
        menu.findItem(R.id.action_post_pin)?.isVisible = actions.canPin
        menu.findItem(R.id.action_post_unpin)?.isVisible = actions.canUnpin
        menu.findItem(R.id.action_post_hide)?.isVisible = actions.canHide
        menu.findItem(R.id.action_post_show)?.isVisible = actions.canShow
    }

    // --- Actions ---------------------------------------------------------------------------------

    private fun onMenuItem(itemId: Int): Boolean {
        when (itemId) {
            R.id.action_post_report -> ReportSheet.newInstance(ReportSheet.TYPE_POST, args.postId)
                .show(childFragmentManager, REPORT_TAG)
            R.id.action_post_delete -> confirmDeletePost()
            R.id.action_post_pin -> viewModel.setPinned(true)
            R.id.action_post_unpin -> viewModel.setPinned(false)
            R.id.action_post_hide -> viewModel.setHidden(true)
            R.id.action_post_show -> viewModel.setHidden(false)
            else -> return false
        }
        return true
    }

    private fun confirmDeletePost() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.post_detail_delete_title)
            .setMessage(R.string.post_detail_delete_message)
            .setNegativeButton(R.string.post_detail_dialog_cancel, null)
            .setPositiveButton(R.string.post_detail_delete_confirm) { _, _ -> viewModel.deletePost() }
            .show()
    }

    private fun onCommentMore(anchor: View, row: CommentRow) {
        PopupMenu(requireContext(), anchor).apply {
            if (row.actions.canReport) menu.add(0, MENU_COMMENT_REPORT, 0, R.string.post_detail_comment_report)
            if (row.actions.canDelete) menu.add(0, MENU_COMMENT_DELETE, 1, R.string.post_detail_comment_delete)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_COMMENT_REPORT -> ReportSheet.newInstance(ReportSheet.TYPE_COMMENT, row.comment.id)
                        .show(childFragmentManager, REPORT_TAG)
                    MENU_COMMENT_DELETE -> confirmDeleteComment(row.comment.id)
                }
                true
            }
            show()
        }
    }

    private fun confirmDeleteComment(commentId: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.post_detail_comment_delete_title)
            .setNegativeButton(R.string.post_detail_dialog_cancel, null)
            .setPositiveButton(R.string.post_detail_delete_confirm) { _, _ -> viewModel.deleteComment(commentId) }
            .show()
    }

    private fun onEvent(event: PostDetailViewModel.Event) {
        when (event) {
            is PostDetailViewModel.Event.Message -> {
                val root = view ?: return
                val text = if (event.arg != null) getString(event.res, event.arg) else getString(event.res)
                Snackbar.make(root, text, Snackbar.LENGTH_SHORT).show()
            }
            PostDetailViewModel.Event.CommentSent -> {
                binding.commentInput.text = null
                hideKeyboard()
                showMessage(R.string.post_detail_comment_sent)
            }
            PostDetailViewModel.Event.PostDeleted -> {
                Toast.makeText(requireContext(), R.string.post_detail_deleted, Toast.LENGTH_SHORT).show()
                findNavController().navigateUp()
            }
        }
    }

    private fun createCommentAdapter() = CommentAdapter.create(
        agoText = { createdAt -> agoText(System.currentTimeMillis(), createdAt) },
        onMore = ::onCommentMore,
    )

    private fun agoText(now: Long, then: Long): String = when (val ago = DateFormats.ago(now, then)) {
        DateFormats.Ago.JustNow -> getString(R.string.post_detail_ago_just_now)
        is DateFormats.Ago.Minutes -> resources.getQuantityString(R.plurals.post_detail_ago_minutes, ago.n, ago.n)
        is DateFormats.Ago.Hours -> resources.getQuantityString(R.plurals.post_detail_ago_hours, ago.n, ago.n)
        is DateFormats.Ago.Days -> resources.getQuantityString(R.plurals.post_detail_ago_days, ago.n, ago.n)
    }

    private companion object {
        const val REPORT_TAG = "report"
        const val MENU_COMMENT_REPORT = 1
        const val MENU_COMMENT_DELETE = 2
        const val COUNTER_THRESHOLD_PERCENT = 80
        const val DISABLED_ALPHA = 0.38f
        const val PLAYING_BUTTON_ALPHA = 0.35f
    }
}

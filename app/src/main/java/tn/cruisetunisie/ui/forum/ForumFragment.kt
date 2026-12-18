package tn.cruisetunisie.ui.forum

import android.os.Bundle
import android.view.Menu
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.FORUM_TAGS
import tn.cruisetunisie.core.PostSort
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.databinding.FragmentForumBinding
import tn.cruisetunisie.ui.common.ReportSheet

/**
 * "Forum" tab (SPEC §5.6): search, Récents / Populaires, tag chips, pull-to-refresh, post cards with like,
 * overflow actions (report, delete, admin pin/hide) and the « Publier » button. Rendering only; logic in
 * [ForumViewModel] and [tn.cruisetunisie.core.ForumLogic].
 */
class ForumFragment : BaseFragment<FragmentForumBinding>(FragmentForumBinding::inflate) {

    private val viewModel: ForumViewModel by viewModels { ForumViewModel.Factory(container) }

    /** Chip view id -> tag (null for « Tous »), rebuilt with the view. */
    private val tagChips = mutableMapOf<Int, String?>()

    private val adapter = postAdapter(object : PostActions {
        override fun onOpen(post: PostEntity) = openPost(post.id)
        override fun onLike(post: PostEntity) = viewModel.toggleLike(post)
        override fun onMore(anchor: View, row: PostRow) = showPostMenu(anchor, row)
    })

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            postsList.adapter = adapter
            postsList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy > SCROLL_SLOP) publishFab.shrink() else if (dy < -SCROLL_SLOP) publishFab.extend()
                }
            })
            forumRefresh.setColorSchemeColors(
                MaterialColors.getColor(forumRefresh, androidx.appcompat.R.attr.colorPrimary),
            )
            forumRefresh.setOnRefreshListener { viewModel.refresh() }

            searchInput.setText(viewModel.query.value.text)
            searchInput.doAfterTextChanged { viewModel.setText(it?.toString().orEmpty()) }
            searchInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) hideKeyboard()
                actionId == EditorInfo.IME_ACTION_SEARCH
            }

            sortGroup.setOnCheckedStateChangeListener { _, ids ->
                viewModel.setSort(if (ids.firstOrNull() == R.id.sortPopular) PostSort.POPULAR else PostSort.RECENT)
            }
            buildTagChips()
            tagGroup.setOnCheckedStateChangeListener { _, ids ->
                val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
                viewModel.setTag(tagChips[id])
            }

            emptyResetButton.setOnClickListener {
                if (showsLoadError()) {
                    viewModel.refresh()
                } else {
                    searchInput.text = null
                    viewModel.resetFilters()
                }
            }
            publishFab.setOnClickListener { createPost() }
        }

        viewModel.ui.collectWithLifecycle(::render)
        viewModel.refreshing.collectWithLifecycle {
            binding.forumRefresh.isRefreshing = it
            render(viewModel.ui.value)
        }
        viewModel.loadFailed.collectWithLifecycle { render(viewModel.ui.value) }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
    }

    /** « Tous » then one chip per forum tag, written « #sortie ». */
    private fun buildTagChips() {
        val group = binding.tagGroup
        group.removeAllViews()
        tagChips.clear()
        val entries = listOf<String?>(null) + FORUM_TAGS
        entries.forEach { tag ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                isCheckable = true
                text = if (tag == null) getString(R.string.forum_tag_all) else getString(R.string.forum_tag_format, tag)
            }
            tagChips[chip.id] = tag
            group.addView(chip)
        }
    }

    private fun render(ui: ForumViewModel.ForumUi?): Unit = with(binding) {
        if (ui == null) return@with
        adapter.submitList(ui.rows)

        val sortChip = if (ui.query.sort == PostSort.POPULAR) R.id.sortPopular else R.id.sortRecent
        if (sortGroup.checkedChipId != sortChip) sortGroup.check(sortChip)

        val tagChip = tagChips.entries.firstOrNull { it.value == ui.query.tag }?.key
        if (tagChip != null && tagGroup.checkedChipId != tagChip) tagGroup.check(tagChip)

        val empty = ui.rows.isEmpty()
        // First load with an empty cache: the pull-to-refresh spinner is the loading state.
        val firstLoad = empty && !ui.hasAnyPost && viewModel.refreshing.value
        emptyCard.isVisible = empty && !firstLoad
        if (empty && !firstLoad) {
            if (showsLoadError()) {
                emptyTitle.setText(R.string.forum_error_title)
                emptyBody.setText(R.string.forum_error_body)
                emptyResetButton.setText(R.string.retry)
                emptyResetButton.isVisible = true
                return@with
            }
            val narrowed = ui.hasAnyPost && (ui.query.tag != null || ui.query.text.isNotBlank())
            emptyTitle.setText(if (narrowed) R.string.forum_empty_filtered_title else R.string.forum_empty_title)
            emptyBody.setText(if (narrowed) R.string.forum_empty_filtered_body else R.string.forum_empty_body)
            emptyResetButton.setText(R.string.forum_empty_reset)
            emptyResetButton.isVisible = narrowed
        }
    }

    /** Error state: the server could not be reached and nothing is cached locally. */
    private fun showsLoadError(): Boolean {
        val ui = viewModel.ui.value ?: return false
        return viewModel.loadFailed.value && !ui.hasAnyPost && !viewModel.refreshing.value
    }

    /**
     * Overflow menu of a card: « Signaler » for other people's posts, « Supprimer » for the author,
     * and for an admin « Épingler / Désépingler », « Masquer / Afficher », « Supprimer ».
     */
    private fun showPostMenu(anchor: View, row: PostRow) {
        val post = row.post
        val popup = PopupMenu(requireContext(), anchor)
        val menu = popup.menu
        if (!row.isMine) menu.add(Menu.NONE, MENU_REPORT, 0, R.string.forum_menu_report)
        if (row.isAdmin) {
            menu.add(Menu.NONE, MENU_PIN, 1, if (post.pinned) R.string.forum_menu_unpin else R.string.forum_menu_pin)
            menu.add(Menu.NONE, MENU_HIDE, 2, if (post.hidden) R.string.forum_menu_show else R.string.forum_menu_hide)
        }
        if (row.isMine || row.isAdmin) menu.add(Menu.NONE, MENU_DELETE, 3, R.string.forum_menu_delete)
        if (menu.size() == 0) return
        popup.setOnMenuItemClickListener { item ->
            if (!viewModel.guardWrite()) return@setOnMenuItemClickListener true
            when (item.itemId) {
                MENU_REPORT -> report(post)
                MENU_PIN -> viewModel.setPinned(post, !post.pinned)
                MENU_HIDE -> viewModel.setHidden(post, !post.hidden)
                MENU_DELETE -> confirmDelete(post)
            }
            true
        }
        popup.show()
    }

    private fun report(post: PostEntity) {
        if (childFragmentManager.findFragmentByTag(REPORT_TAG) != null) return
        ReportSheet.newInstance(TARGET_POST, post.id).show(childFragmentManager, REPORT_TAG)
    }

    private fun confirmDelete(post: PostEntity) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.forum_delete_title)
            .setMessage(R.string.forum_delete_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ -> viewModel.deletePost(post) }
            .show()
    }

    private fun createPost() {
        if (!viewModel.canWrite()) {
            showMessage(R.string.error_banned)
            return
        }
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.forumFragment) {
            nav.navigate(ForumFragmentDirections.actionForumFragmentToCreatePostFragment())
        }
    }

    private fun openPost(postId: String) {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.forumFragment) {
            nav.navigate(ForumFragmentDirections.actionForumFragmentToPostDetailFragment(postId))
        }
    }

    private companion object {
        const val SCROLL_SLOP = 8
        const val MENU_REPORT = 1
        const val MENU_PIN = 2
        const val MENU_HIDE = 3
        const val MENU_DELETE = 4
        const val REPORT_TAG = "report"
        const val TARGET_POST = "post"
    }
}

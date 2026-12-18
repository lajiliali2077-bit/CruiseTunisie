package tn.cruisetunisie.ui.groups

import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.core.GroupLogic
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.databinding.DialogJoinCodeBinding
import tn.cruisetunisie.databinding.FragmentGroupsBinding
import tn.cruisetunisie.databinding.ItemGroupBinding

/**
 * Groups tab (SPEC §5.2): my groups, public groups to discover (search + pull-to-refresh),
 * join with an invite code, create a group. Rendering only; the logic is in [GroupsViewModel].
 */
class GroupsFragment : BaseFragment<FragmentGroupsBinding>(FragmentGroupsBinding::inflate) {

    private val viewModel: GroupsViewModel by viewModels { GroupsViewModelFactory(container) }

    private val myAdapter = GenericListAdapter<GroupsViewModel.GroupRow, ItemGroupBinding>(
        inflate = ItemGroupBinding::inflate,
        sameItem = { a, b -> a.group.id == b.group.id },
        bind = { b, row, _ -> bindRow(b, row, discover = false) },
        onClick = { openGroup(it.group.id) },
    )

    private val discoverAdapter = GenericListAdapter<GroupsViewModel.GroupRow, ItemGroupBinding>(
        inflate = ItemGroupBinding::inflate,
        sameItem = { a, b -> a.group.id == b.group.id },
        bind = { b, row, _ -> bindRow(b, row, discover = true) },
        onClick = { openGroup(it.group.id) },
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            myGroupsList.adapter = myAdapter
            discoverList.adapter = discoverAdapter
            groupsRefresh.setColorSchemeColors(
                MaterialColors.getColor(groupsRefresh, androidx.appcompat.R.attr.colorPrimary),
            )
            groupsRefresh.setOnRefreshListener { viewModel.refresh() }
            joinCodeButton.setOnClickListener { showJoinCodeDialog() }
            createGroupFab.setOnClickListener {
                if (viewModel.canWrite()) {
                    val nav = findNavController()
                    if (nav.currentDestination?.id == R.id.groupsFragment) nav.navigate(R.id.action_groups_to_createGroup)
                } else {
                    showMessage(R.string.error_banned)
                }
            }
            searchInput.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
            searchInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) hideKeyboard()
                actionId == EditorInfo.IME_ACTION_SEARCH
            }
            // The extended FAB shrinks to its icon while scrolling down, so it never hides a Join button for long.
            groupsScroll.setOnScrollChangeListener(
                NestedScrollView.OnScrollChangeListener { _, _, y, _, oldY ->
                    if (y > oldY + SCROLL_SLOP) createGroupFab.shrink() else if (y < oldY - SCROLL_SLOP) createGroupFab.extend()
                },
            )
        }

        viewModel.myGroups.collectWithLifecycle(::renderMine)
        viewModel.discover.collectWithLifecycle(::renderDiscover)
        viewModel.refreshing.collectWithLifecycle { binding.groupsRefresh.isRefreshing = it }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        viewModel.openGroup.collectWithLifecycle { openGroup(it) }
    }

    private fun renderMine(state: UiState<List<GroupsViewModel.GroupRow>>): Unit = with(binding) {
        myGroupsError.isVisible = state is UiState.Error
        when (state) {
            UiState.Loading -> myGroupsEmpty.isVisible = false
            UiState.Empty -> {
                myAdapter.submitList(emptyList())
                myGroupsEmpty.isVisible = true
            }
            is UiState.Success -> {
                myAdapter.submitList(state.data)
                myGroupsEmpty.isVisible = false
            }
            is UiState.Error -> {
                myGroupsEmpty.isVisible = false
                myGroupsError.setText(state.messageRes)
            }
        }
    }

    private fun renderDiscover(ui: GroupsViewModel.DiscoverUi?): Unit = with(binding) {
        if (ui == null) return@with
        discoverAdapter.submitList(ui.items)
        discoverEmpty.isVisible = ui.items.isEmpty()
        discoverEmpty.text = when {
            !ui.hasAny -> getString(R.string.groups_discover_empty)
            else -> getString(R.string.groups_search_empty, ui.query)
        }
    }

    private fun bindRow(b: ItemGroupBinding, row: GroupsViewModel.GroupRow, discover: Boolean) {
        val group = row.group
        val res = b.root.resources
        b.name.text = group.name
        b.description.text = group.description
        b.description.isVisible = group.description.isNotBlank()
        b.memberCount.text = GroupBinders.memberCount(res, group.memberCount)
        GroupBinders.bindVisibility(b.visibilityIcon, group.isPublic)
        GroupBinders.bindCover(b.coverImage, b.coverMonogram, group.coverUrl, group.name)
        b.coverImage.contentDescription = res.getString(R.string.groups_cover_description, group.name)

        val showJoin = discover && !row.isMember
        b.joinButton.isVisible = showJoin
        b.memberLabel.isVisible = discover && row.isMember
        if (showJoin) {
            b.joinButton.isEnabled = !row.joining
            b.joinButton.setText(if (row.joining) R.string.groups_action_joining else R.string.groups_action_join)
            b.joinButton.contentDescription = res.getString(R.string.groups_action_join_description, group.name)
            b.joinButton.setOnClickListener { viewModel.join(group) }
        } else {
            b.joinButton.setOnClickListener(null)
        }
    }

    /** Code dialog: validates with [GroupLogic] before closing, so a typo keeps the dialog open. */
    private fun showJoinCodeDialog() {
        if (!viewModel.canWrite()) {
            showMessage(R.string.error_banned)
            return
        }
        val content = DialogJoinCodeBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.groups_code_dialog_title)
            .setView(content.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.groups_code_confirm, null)
            .create()
        val submit = {
            val code = GroupLogic.normalizeCode(content.codeInput.text?.toString().orEmpty())
            if (GroupLogic.isValidCode(code)) {
                dialog.dismiss()
                viewModel.joinByCode(code)
            } else {
                content.codeLayout.error = getString(R.string.group_error_code_invalid)
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { submit() }
            content.codeInput.requestFocus()
        }
        content.codeInput.doAfterTextChanged { content.codeLayout.error = null }
        content.codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) submit()
            actionId == EditorInfo.IME_ACTION_DONE
        }
        dialog.show()
    }

    private fun openGroup(groupId: String) {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.groupsFragment) {
            nav.navigate(R.id.action_groups_to_groupDetail, bundleOf(ARG_GROUP_ID to groupId))
        }
    }

    private companion object {
        const val ARG_GROUP_ID = "groupId"
        const val SCROLL_SLOP = 8
    }
}

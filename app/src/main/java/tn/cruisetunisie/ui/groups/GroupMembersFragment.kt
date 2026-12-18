package tn.cruisetunisie.ui.groups

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Menu
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.databinding.FragmentGroupMembersBinding
import tn.cruisetunisie.databinding.ItemGroupMemberBinding

/**
 * "Membres" tab: members sorted by role then name, role badge, and for the owner/moderators a
 * per-row menu (promote, demote, remove), each confirmed in a dialog. Shares [GroupDetailViewModel].
 */
class GroupMembersFragment : BaseFragment<FragmentGroupMembersBinding>(FragmentGroupMembersBinding::inflate) {

    private val groupId: String by lazy { requireArguments().getString(ARG_GROUP_ID).orEmpty() }

    private val viewModel: GroupDetailViewModel by viewModels(
        ownerProducer = { requireParentFragment() },
        factoryProducer = { GroupsViewModelFactory(container, groupId) },
    )

    private val adapter = GenericListAdapter<GroupDetailViewModel.MemberRow, ItemGroupMemberBinding>(
        inflate = ItemGroupMemberBinding::inflate,
        sameItem = { a, b -> a.member.uid == b.member.uid },
        bind = { b, row, _ -> bindMember(b, row) },
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.membersList.adapter = adapter
        viewModel.members.collectWithLifecycle { rows ->
            binding.membersLoading.isVisible = rows == null
            if (rows == null) return@collectWithLifecycle
            adapter.submitList(rows)
            binding.membersEmpty.isVisible = rows.isEmpty()
        }
    }

    /** The parent detail screen already handles the window insets. */
    override fun applyInsets(root: View) = Unit

    private fun bindMember(b: ItemGroupMemberBinding, row: GroupDetailViewModel.MemberRow) {
        val ctx = b.root.context
        val m = row.member
        val name = m.displayName.ifBlank { ctx.getString(R.string.group_role_member) }
        b.name.text = if (row.isMe) ctx.getString(R.string.group_member_you, name) else name
        b.since.text = ctx.getString(R.string.group_member_since, DateFormats.formatDate(m.joinedAt))
        b.avatarInitial.text = GroupBinders.monogram(name)
        b.avatar.contentDescription = ctx.getString(R.string.group_member_avatar_description, name)

        b.roleBadge.setText(GroupBinders.roleLabel(m.role))
        val (bgAttr, textAttr) = when (m.role) {
            GroupRole.OWNER -> com.google.android.material.R.attr.colorPrimaryContainer to
                com.google.android.material.R.attr.colorOnPrimaryContainer
            GroupRole.MODERATOR -> R.attr.colorSurfaceRaised to com.google.android.material.R.attr.colorOnSurface
            GroupRole.MEMBER -> null to R.attr.colorTextSecondary
        }
        b.roleBadge.chipBackgroundColor = ColorStateList.valueOf(
            if (bgAttr == null) android.graphics.Color.TRANSPARENT else MaterialColors.getColor(b.roleBadge, bgAttr),
        )
        b.roleBadge.setTextColor(MaterialColors.getColor(b.roleBadge, textAttr))

        b.moreButton.isVisible = row.hasActions
        if (row.hasActions) {
            b.moreButton.contentDescription = ctx.getString(R.string.group_member_actions, name)
            b.moreButton.setOnClickListener { showActions(it, row, name) }
        } else {
            b.moreButton.setOnClickListener(null)
        }
    }

    private fun showActions(anchor: View, row: GroupDetailViewModel.MemberRow, name: String) {
        val popup = PopupMenu(requireContext(), anchor)
        if (row.canPromote) popup.menu.add(Menu.NONE, ACTION_PROMOTE, 0, R.string.group_member_promote)
        if (row.canDemote) popup.menu.add(Menu.NONE, ACTION_DEMOTE, 1, R.string.group_member_demote)
        if (row.canRemove) popup.menu.add(Menu.NONE, ACTION_REMOVE, 2, R.string.group_member_remove)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                ACTION_PROMOTE -> confirm(
                    getString(R.string.group_member_promote_title, name),
                    getString(R.string.group_member_promote_message),
                ) { viewModel.promote(row.member.uid) }
                ACTION_DEMOTE -> confirm(
                    getString(R.string.group_member_demote_title, name),
                    getString(R.string.group_member_demote_message, name),
                ) { viewModel.demote(row.member.uid) }
                ACTION_REMOVE -> confirm(
                    getString(R.string.group_member_remove_title, name),
                    getString(R.string.group_member_remove_message),
                ) { viewModel.remove(row.member.uid) }
            }
            true
        }
        popup.show()
    }

    private fun confirm(title: String, message: String, action: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.group_member_confirm) { _, _ -> action() }
            .show()
    }

    companion object {
        private const val ARG_GROUP_ID = "groupId"
        private const val ACTION_PROMOTE = 1
        private const val ACTION_DEMOTE = 2
        private const val ACTION_REMOVE = 3

        fun newInstance(groupId: String): GroupMembersFragment =
            GroupMembersFragment().apply { arguments = bundleOf(ARG_GROUP_ID to groupId) }
    }
}

package tn.cruisetunisie.ui.groups

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayoutMediator
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.toast
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.databinding.FragmentGroupDetailBinding

/**
 * Group detail (SPEC §5.2): cover banner, invite code (share with ACTION_SEND, copy), entry to the
 * voice room, and the Chat / Membres / Événements tabs in a ViewPager2. Non-members of a public
 * group see a join panel instead of the tabs.
 */
class GroupDetailFragment : BaseFragment<FragmentGroupDetailBinding>(FragmentGroupDetailBinding::inflate) {

    private val groupId: String by lazy { requireArguments().getString(ARG_GROUP_ID).orEmpty() }

    private val viewModel: GroupDetailViewModel by viewModels { GroupsViewModelFactory(container, groupId) }

    private var mediator: TabLayoutMediator? = null
    private var shownCoverUrl: String? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        shownCoverUrl = null
        with(binding) {
            detailToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            detailToolbar.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_group_voice -> {
                        openVoiceRoom()
                        true
                    }
                    R.id.action_group_leave -> {
                        confirmLeave()
                        true
                    }
                    else -> false
                }
            }
            copyCodeButton.setOnClickListener { copyCode() }
            shareCodeButton.setOnClickListener { shareCode() }
            joinButton.setOnClickListener { viewModel.join() }
        }
        viewModel.ui.collectWithLifecycle(::render)
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        viewModel.left.collectWithLifecycle {
            requireContext().toast(R.string.group_detail_left)
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.groupDetailFragment) nav.navigateUp()
        }
    }

    override fun onDestroyView() {
        mediator?.detach()
        mediator = null
        binding.groupPager.adapter = null
        super.onDestroyView()
    }

    /**
     * Status bar on top; navigation bar or keyboard at the bottom so the chat input stays visible.
     * The insets are consumed here: the tab fragments inside the pager must not pad themselves again.
     */
    override fun applyInsets(root: View) {
        val top = root.paddingTop
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(v.paddingLeft, top + bars.top, v.paddingRight, bottom + maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun render(ui: GroupDetailViewModel.DetailUi): Unit = with(binding) {
        detailLoading.isVisible = !ui.loaded
        val group = ui.group
        notFoundText.isVisible = ui.loaded && group == null
        val menu = detailToolbar.menu
        menu.findItem(R.id.action_group_voice)?.isVisible = group != null && ui.isMember
        menu.findItem(R.id.action_group_leave)?.isVisible = group != null && ui.isMember
        if (group == null) {
            groupName.text = ""
            visibilityIcon.isVisible = false
            visibilityLabel.isVisible = false
            memberCount.isVisible = false
            inviteStrip.isVisible = false
            joinPanel.isVisible = false
            tabsContainer.isVisible = false
            return@with
        }

        bindHeader(group)
        inviteStrip.isVisible = ui.isMember
        inviteCode.text = group.inviteCode
        tabsContainer.isVisible = ui.isMember
        joinPanel.isVisible = !ui.isMember
        if (ui.isMember) {
            setupPagerOnce()
        } else {
            groupDescription.text = group.description
            groupDescription.isVisible = group.description.isNotBlank()
            joinPrompt.setText(if (group.isPublic) R.string.group_detail_join_prompt else R.string.group_detail_private_prompt)
            joinButton.isVisible = group.isPublic
        }
    }

    private fun bindHeader(group: GroupEntity): Unit = with(binding) {
        groupName.text = group.name
        memberCount.isVisible = true
        memberCount.text = GroupBinders.memberCount(resources, group.memberCount)
        visibilityIcon.isVisible = true
        visibilityLabel.isVisible = true
        GroupBinders.bindVisibility(visibilityIcon, group.isPublic)
        visibilityLabel.setText(if (group.isPublic) R.string.groups_visibility_public else R.string.groups_visibility_private)
        if (group.coverUrl != shownCoverUrl) {
            shownCoverUrl = group.coverUrl
            GroupBinders.bindCover(coverImage, coverMonogram, group.coverUrl, group.name)
        } else if (group.coverUrl.isNullOrBlank()) {
            coverMonogram.text = GroupBinders.monogram(group.name)
        }
    }

    /** The pager is attached only once I am a member (the chat is readable by members only). */
    private fun setupPagerOnce() = with(binding) {
        if (groupPager.adapter != null) return@with
        groupPager.adapter = GroupPagerAdapter(childFragmentManager, viewLifecycleOwner.lifecycle, groupId)
        mediator = TabLayoutMediator(groupTabs, groupPager) { tab, position ->
            tab.setText(GroupPagerAdapter.TABS[position])
        }.also { it.attach() }
    }

    // --- Invite code -----------------------------------------------------------------------------

    private fun shareCode() {
        val group = viewModel.ui.value.group ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.group_detail_share_subject, group.name))
            putExtra(Intent.EXTRA_TEXT, getString(R.string.group_detail_share_text, group.name, group.inviteCode))
        }
        try {
            startActivity(Intent.createChooser(send, getString(R.string.group_detail_share_chooser)))
        } catch (_: ActivityNotFoundException) {
            copyCode()
        }
    }

    private fun copyCode() {
        val group = viewModel.ui.value.group ?: return
        val clipboard = requireContext().getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.group_detail_clip_label), group.inviteCode))
        // Android 13+ shows its own confirmation when something is copied.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) showMessage(R.string.group_detail_invite_copied)
    }

    // --- Actions ---------------------------------------------------------------------------------

    private fun openVoiceRoom() {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.groupDetailFragment) {
            nav.navigate(R.id.action_groupDetail_to_voiceRoom, bundleOf(ARG_GROUP_ID to groupId))
        }
    }

    /** The owner cannot leave (GroupLogic.canLeave): explain instead of asking for confirmation. */
    private fun confirmLeave() {
        val group = viewModel.ui.value.group ?: return
        if (!viewModel.canLeave()) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.group_detail_owner_title)
                .setMessage(R.string.group_detail_owner_message)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.group_detail_leave_title, group.name))
            .setMessage(R.string.group_detail_leave_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.group_detail_leave_confirm) { _, _ -> viewModel.leave() }
            .show()
    }

    companion object {
        const val ARG_GROUP_ID = "groupId"
    }
}

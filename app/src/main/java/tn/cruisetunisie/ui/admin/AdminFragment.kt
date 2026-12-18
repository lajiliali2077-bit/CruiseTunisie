package tn.cruisetunisie.ui.admin

import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.View
import androidx.annotation.StringRes
import androidx.core.os.bundleOf
import androidx.core.text.inSpans
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import coil3.load
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.AdminLogic
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.core.ReportTarget
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.core.UserFilter
import tn.cruisetunisie.core.UserSort
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.repo.AdminCounters
import tn.cruisetunisie.data.repo.AdminTarget
import tn.cruisetunisie.databinding.FragmentAdminBinding
import tn.cruisetunisie.databinding.ItemAdminCounterBinding
import tn.cruisetunisie.databinding.ItemAdminMemberBinding
import tn.cruisetunisie.databinding.ItemAdminReportBinding
import tn.cruisetunisie.ui.friends.FriendsLogic

/**
 * Administration screen (SPEC §5.7): an instrument-cluster readout of 4 counters, then three panes under a
 * TabLayout (report queue, members, moderated content). Rendering only: state and actions live in [AdminViewModel].
 * Defense in depth: the entry is hidden for non-admins, firestore.rules refuse their writes, and this screen shows
 * a blocked state then pops back if a non-admin reaches it anyway (deep link, stale back stack).
 */
class AdminFragment : BaseFragment<FragmentAdminBinding>(FragmentAdminBinding::inflate) {

    private val viewModel: AdminViewModel by viewModels { AdminViewModel.factory(container) }

    private val reportsAdapter = GenericListAdapter<ReportRow, ItemAdminReportBinding>(
        inflate = ItemAdminReportBinding::inflate,
        sameItem = { a, b -> a.report.id == b.report.id },
        bind = { b, row, _ -> bindReport(b, row) },
    )

    private val membersAdapter = GenericListAdapter<MemberRow, ItemAdminMemberBinding>(
        inflate = ItemAdminMemberBinding::inflate,
        sameItem = { a, b -> a.user.uid == b.user.uid },
        bind = { b, row, _ -> bindMember(b, row) },
        onClick = { navigate(AdminTarget.User(it.user.uid)) },
    )

    private val contentAdapter = AdminContentAdapter(
        onOpen = { row ->
            when (row) {
                is ContentRow.HiddenPost -> navigate(AdminTarget.Post(row.post.id))
                is ContentRow.PinnedPost -> navigate(AdminTarget.Post(row.post.id))
                is ContentRow.HiddenEvent -> navigate(AdminTarget.Event(row.event.id))
                is ContentRow.Header -> Unit
            }
        },
        onAction = { row ->
            when (row) {
                is ContentRow.HiddenPost -> viewModel.showPost(row.post)
                is ContentRow.PinnedPost -> viewModel.unpin(row.post)
                is ContentRow.HiddenEvent -> viewModel.showEvent(row.event)
                is ContentRow.Header -> Unit
            }
        },
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!viewModel.isAdmin) {
            showBlocked()
            return
        }
        with(binding) {
            adminToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            setupCounter(counterUsers, R.string.admin_counter_users)
            setupCounter(counterEvents, R.string.admin_counter_events)
            setupCounter(counterPosts, R.string.admin_counter_posts)
            setupCounter(counterReports, R.string.admin_counter_reports)

            reportsList.adapter = reportsAdapter
            membersList.adapter = membersAdapter
            contentList.adapter = contentAdapter

            adminTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) = viewModel.selectTab(tab.position)
                override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                override fun onTabReselected(tab: TabLayout.Tab) = Unit
            })

            adminRefresh.setColorSchemeColors(
                MaterialColors.getColor(adminRefresh, androidx.appcompat.R.attr.colorPrimary),
            )
            adminRefresh.setOnRefreshListener { viewModel.refresh() }
            // The refresh layout wraps all panes: it may only trigger when the visible list is at its top.
            adminRefresh.setOnChildScrollUpCallback { _, _ -> visibleList().canScrollVertically(-1) }

            membersSearchInput.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }
            membersFilterGroup.setOnCheckedStateChangeListener { _, ids ->
                viewModel.setFilter(
                    when (ids.firstOrNull()) {
                        R.id.chipFilterBanned -> UserFilter.BANNED
                        R.id.chipFilterAdmins -> UserFilter.ADMINS
                        else -> UserFilter.ALL
                    },
                )
            }
            membersSortGroup.setOnCheckedStateChangeListener { _, ids ->
                viewModel.setSort(if (ids.firstOrNull() == R.id.chipSortNewest) UserSort.NEWEST else UserSort.NAME)
            }
        }

        viewModel.tab.collectWithLifecycle(::renderTab)
        viewModel.counters.collectWithLifecycle(::renderCounters)
        viewModel.reports.collectWithLifecycle(::renderReports)
        viewModel.members.collectWithLifecycle(::renderMembers)
        viewModel.content.collectWithLifecycle(::renderContent)
        viewModel.refreshing.collectWithLifecycle {
            binding.adminRefresh.isRefreshing = it
            renderReports(viewModel.reports.value)
        }
        viewModel.loadFailed.collectWithLifecycle { renderReports(viewModel.reports.value) }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        viewModel.navigation.collectWithLifecycle(::navigate)
        // Refreshes "il y a X min" once a minute while the screen is visible.
        flow {
            while (true) {
                delay(REFRESH_MS)
                emit(Unit)
            }
        }.collectWithLifecycle { reportsAdapter.notifyItemRangeChanged(0, reportsAdapter.itemCount) }
    }

    // ---------------------------------------------------------------- blocked state

    private fun showBlocked(): Unit = with(binding) {
        adminContent.isVisible = false
        adminBlocked.isVisible = true
        adminBlockedBack.setOnClickListener { leave() }
        viewLifecycleOwner.lifecycleScope.launch {
            delay(BLOCKED_DELAY_MS)
            leave()
        }
    }

    private fun leave() {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.adminFragment) nav.navigateUp()
    }

    // ---------------------------------------------------------------- readout

    private fun setupCounter(cell: ItemAdminCounterBinding, @StringRes label: Int) {
        cell.counterLabel.setText(label)
        renderCounter(cell, value = 0, alert = false)
    }

    private fun renderCounters(counters: AdminCounters?): Unit = with(binding) {
        val c = counters ?: AdminCounters(0, 0, 0, 0)
        renderCounter(counterUsers, c.users, alert = false)
        renderCounter(counterEvents, c.upcomingEvents, alert = false)
        renderCounter(counterPosts, c.posts, alert = false)
        renderCounter(counterReports, c.openReports, alert = c.openReports > 0)
        readoutPanel.contentDescription = getString(
            R.string.admin_readout_description, c.users, c.upcomingEvents, c.posts, c.openReports,
        )
        val reportsTab = adminTabs.getTabAt(AdminViewModel.TAB_REPORTS) ?: return@with
        if (c.openReports > 0) reportsTab.orCreateBadge.number = c.openReports else reportsTab.removeBadge()
    }

    /**
     * Odometer-style value: always 3 digits, the leading zeros drawn in the outline color ("ghost" digits) so the
     * figures stay aligned like a dashboard; the tick above lights up when the value is not zero (red for an alert).
     */
    private fun renderCounter(cell: ItemAdminCounterBinding, value: Int, alert: Boolean) {
        val view = cell.counterValue
        val ghostColor = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOutline)
        val valueColor = if (alert) {
            MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary)
        } else {
            MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface)
        }
        val (ghost, digits) = AdminLogic.readoutDigits(value)
        view.text = SpannableStringBuilder()
            .inSpans(ForegroundColorSpan(ghostColor)) { append(ghost) }
            .inSpans(ForegroundColorSpan(valueColor)) { append(digits) }
        cell.counterTick.setBackgroundColor(
            when {
                alert -> valueColor
                value > 0 -> MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface)
                else -> ghostColor
            },
        )
    }

    // ---------------------------------------------------------------- panes

    private fun renderTab(index: Int): Unit = with(binding) {
        if (adminTabs.selectedTabPosition != index) adminTabs.getTabAt(index)?.select()
        paneReports.isVisible = index == AdminViewModel.TAB_REPORTS
        paneMembers.isVisible = index == AdminViewModel.TAB_MEMBERS
        paneContent.isVisible = index == AdminViewModel.TAB_CONTENT
    }

    private fun visibleList() = when (viewModel.tab.value) {
        AdminViewModel.TAB_MEMBERS -> binding.membersList
        AdminViewModel.TAB_CONTENT -> binding.contentList
        else -> binding.reportsList
    }

    private fun renderReports(state: UiState<List<ReportRow>>): Unit = with(binding) {
        val rows = (state as? UiState.Success)?.data.orEmpty()
        reportsAdapter.submitList(rows)
        // While the first refresh runs, the pull-to-refresh spinner is the loading state.
        val showEmpty = state is UiState.Empty && !viewModel.refreshing.value
        reportsEmpty.isVisible = showEmpty
        if (showEmpty) {
            val failed = viewModel.loadFailed.value
            reportsEmptyTitle.setText(if (failed) R.string.admin_error_load_title else R.string.admin_reports_empty_title)
            reportsEmptyBody.setText(if (failed) R.string.admin_error_load_body else R.string.admin_reports_empty_body)
        }
    }

    private fun renderMembers(state: UiState<AdminViewModel.MembersUi>): Unit = with(binding) {
        when (state) {
            UiState.Loading -> membersEmpty.isVisible = false
            UiState.Empty -> {
                membersAdapter.submitList(emptyList())
                membersEmpty.setText(R.string.admin_members_none)
                membersEmpty.isVisible = true
            }
            is UiState.Success -> {
                membersAdapter.submitList(state.data.rows)
                membersEmpty.setText(R.string.admin_members_empty)
                membersEmpty.isVisible = state.data.rows.isEmpty()
            }
            is UiState.Error -> {
                membersEmpty.setText(state.messageRes)
                membersEmpty.isVisible = true
            }
        }
    }

    private fun renderContent(state: UiState<List<ContentRow>>): Unit = with(binding) {
        contentAdapter.submitList((state as? UiState.Success)?.data.orEmpty())
        contentEmpty.isVisible = state is UiState.Empty
    }

    // ---------------------------------------------------------------- rows

    private fun bindReport(b: ItemAdminReportBinding, row: ReportRow) {
        val ctx = b.root.context
        b.reportType.setText(
            when (row.target) {
                ReportTarget.POST -> R.string.admin_report_type_post
                ReportTarget.COMMENT -> R.string.admin_report_type_comment
                ReportTarget.USER -> R.string.admin_report_type_user
                ReportTarget.EVENT -> R.string.admin_report_type_event
                ReportTarget.UNKNOWN -> R.string.admin_report_type_unknown
            },
        )
        b.reportAgo.text = agoText(System.currentTimeMillis(), row.report.createdAt)
        b.reportReason.text = row.report.reason
        b.reportReporter.text = row.reporterName?.let { ctx.getString(R.string.admin_report_by, it) }
            ?: ctx.getString(R.string.admin_report_by_unknown)
        b.reportOpen.isVisible = row.target != ReportTarget.UNKNOWN
        b.reportHide.isVisible = row.target == ReportTarget.POST || row.target == ReportTarget.EVENT ||
            row.target == ReportTarget.COMMENT
        b.reportOpen.setOnClickListener { viewModel.open(row) }
        b.reportHide.setOnClickListener { viewModel.hideContent(row) }
        b.reportDismiss.setOnClickListener { viewModel.dismiss(row) }
    }

    private fun bindMember(b: ItemAdminMemberBinding, row: MemberRow) {
        val ctx = b.root.context
        val user = row.user
        val name = user.displayName.ifBlank { user.username }
        b.name.text = name
        b.username.text = ctx.getString(R.string.admin_member_username, user.username)
        b.avatar.contentDescription = ctx.getString(R.string.admin_member_avatar, name)
        if (user.avatarUrl.isNullOrBlank()) {
            b.avatar.setImageDrawable(null)
            b.avatarInitial.text = FriendsLogic.initialOf(user.displayName, user.username)
            b.avatarInitial.isVisible = true
        } else {
            b.avatarInitial.isVisible = false
            b.avatar.load(user.avatarUrl)
        }
        b.badgeBanned.isVisible = user.banned
        when {
            row.isMe -> {
                b.badgeRole.setText(R.string.admin_member_you)
                b.badgeRole.isVisible = true
            }
            user.role == Role.ADMIN -> {
                b.badgeRole.setText(R.string.admin_member_admin)
                b.badgeRole.isVisible = true
            }
            else -> b.badgeRole.isVisible = false
        }
        b.action.isVisible = row.canBan
        b.action.setText(if (user.banned) R.string.admin_member_unban else R.string.admin_member_ban)
        b.action.setOnClickListener { confirmBan(row) }
    }

    private fun confirmBan(row: MemberRow) {
        val ban = !row.user.banned
        val name = row.user.displayName.ifBlank { row.user.username }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(if (ban) R.string.admin_ban_title else R.string.admin_unban_title, name))
            .setMessage(if (ban) R.string.admin_ban_message else R.string.admin_unban_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(if (ban) R.string.admin_ban_confirm else R.string.admin_unban_confirm) { _, _ ->
                viewModel.setBanned(row, ban)
            }
            .show()
    }

    private fun agoText(now: Long, then: Long): String = when (val ago = DateFormats.ago(now, then)) {
        DateFormats.Ago.JustNow -> getString(R.string.admin_ago_just_now)
        is DateFormats.Ago.Minutes -> resources.getQuantityString(R.plurals.admin_ago_minutes, ago.n, ago.n)
        is DateFormats.Ago.Hours -> resources.getQuantityString(R.plurals.admin_ago_hours, ago.n, ago.n)
        is DateFormats.Ago.Days -> resources.getQuantityString(R.plurals.admin_ago_days, ago.n, ago.n)
    }

    private fun navigate(target: AdminTarget) {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.adminFragment) return
        when (target) {
            is AdminTarget.Post -> nav.navigate(R.id.action_admin_to_postDetail, bundleOf("postId" to target.postId))
            is AdminTarget.Event -> nav.navigate(R.id.action_admin_to_eventDetail, bundleOf("eventId" to target.eventId))
            is AdminTarget.User -> nav.navigate(R.id.action_admin_to_userProfile, bundleOf("uid" to target.uid))
        }
    }

    private companion object {
        const val REFRESH_MS = 60_000L
        const val BLOCKED_DELAY_MS = 1_500L
    }
}

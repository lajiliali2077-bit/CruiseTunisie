package tn.cruisetunisie.ui.friends

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import coil3.load
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.FriendItem
import tn.cruisetunisie.core.FriendSort
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.data.repo.FriendRequestItem
import tn.cruisetunisie.data.repo.UserSearchItem
import tn.cruisetunisie.databinding.FragmentFriendsBinding
import tn.cruisetunisie.databinding.ItemFriendBinding
import tn.cruisetunisie.databinding.ItemFriendRequestBinding
import tn.cruisetunisie.databinding.ItemUserSearchBinding

/**
 * Friends screen (SPEC §5.5): three panes under a TabLayout (friends, requests, username search).
 * All state lives in [FriendsViewModel]; this class only renders it and forwards taps.
 */
class FriendsFragment : BaseFragment<FragmentFriendsBinding>(FragmentFriendsBinding::inflate) {

    private val viewModel: FriendsViewModel by viewModels { FriendsViewModel.factory(container) }

    private val friendsAdapter = GenericListAdapter<FriendItem, ItemFriendBinding>(
        inflate = ItemFriendBinding::inflate,
        sameItem = { a, b -> a.uid == b.uid },
        bind = { b, item, _ -> bindFriend(b, item) },
        onClick = { openProfile(it.uid) },
    )

    private val incomingAdapter = GenericListAdapter<FriendRequestItem, ItemFriendRequestBinding>(
        inflate = ItemFriendRequestBinding::inflate,
        sameItem = { a, b -> a.friendshipId == b.friendshipId },
        bind = { b, item, _ -> bindRequest(b, item, incoming = true) },
        onClick = { openProfile(it.uid) },
    )

    private val outgoingAdapter = GenericListAdapter<FriendRequestItem, ItemFriendRequestBinding>(
        inflate = ItemFriendRequestBinding::inflate,
        sameItem = { a, b -> a.friendshipId == b.friendshipId },
        bind = { b, item, _ -> bindRequest(b, item, incoming = false) },
        onClick = { openProfile(it.uid) },
    )

    private val searchAdapter = GenericListAdapter<UserSearchItem, ItemUserSearchBinding>(
        inflate = ItemUserSearchBinding::inflate,
        sameItem = { a, b -> a.uid == b.uid },
        bind = { b, item, _ -> bindSearchResult(b, item) },
        onClick = { openProfile(it.uid) },
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            friendsToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            friendsList.adapter = friendsAdapter
            requestsIncomingList.adapter = incomingAdapter
            requestsOutgoingList.adapter = outgoingAdapter
            searchList.adapter = searchAdapter

            friendsTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) = viewModel.selectTab(tab.position)
                override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                override fun onTabReselected(tab: TabLayout.Tab) = Unit
            })
            friendsSortGroup.setOnCheckedStateChangeListener { _: ChipGroup, ids: List<Int> ->
                val sort = if (ids.firstOrNull() == R.id.chipSortAlpha) FriendSort.ALPHABETICAL else FriendSort.RECENT_ACTIVITY
                viewModel.setSort(sort)
            }
            friendsFilterInput.doAfterTextChanged { viewModel.setFilter(it?.toString().orEmpty()) }
            friendsEmptyAction.setOnClickListener { friendsTabs.getTabAt(FriendsViewModel.TAB_SEARCH)?.select() }
            searchInput.doAfterTextChanged { viewModel.setSearchQuery(it?.toString().orEmpty()) }
            searchInput.setOnEditorActionListener { _, actionId, _ -> actionId == EditorInfo.IME_ACTION_SEARCH }
        }

        viewModel.tab.collectWithLifecycle(::renderTab)
        viewModel.friends.collectWithLifecycle(::renderFriends)
        viewModel.requests.collectWithLifecycle(::renderRequests)
        viewModel.search.collectWithLifecycle(::renderSearch)
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        // Refreshes "il y a X min" once a minute while the screen is visible.
        flow {
            while (true) {
                delay(REFRESH_MS)
                emit(Unit)
            }
        }.collectWithLifecycle { friendsAdapter.notifyItemRangeChanged(0, friendsAdapter.itemCount) }
    }

    private fun renderTab(index: Int): Unit = with(binding) {
        if (friendsTabs.selectedTabPosition != index) friendsTabs.getTabAt(index)?.select()
        paneFriends.isVisible = index == FriendsViewModel.TAB_FRIENDS
        paneRequests.isVisible = index == FriendsViewModel.TAB_REQUESTS
        paneSearch.isVisible = index == FriendsViewModel.TAB_SEARCH
    }

    private fun renderFriends(state: UiState<FriendsViewModel.FriendsUi>): Unit = with(binding) {
        friendsLoading.isVisible = state is UiState.Loading
        when (state) {
            UiState.Loading -> {
                friendsEmpty.isVisible = false
                friendsFilterEmpty.isVisible = false
            }
            UiState.Empty -> {
                friendsAdapter.submitList(emptyList())
                friendsEmpty.isVisible = true
                friendsFilterEmpty.isVisible = false
                friendsSortGroup.isVisible = false
                friendsFilterLayout.isVisible = false
            }
            is UiState.Success -> {
                val ui = state.data
                friendsAdapter.submitList(ui.items)
                friendsEmpty.isVisible = false
                friendsSortGroup.isVisible = true
                friendsFilterLayout.isVisible = true
                friendsFilterEmpty.isVisible = ui.items.isEmpty()
                friendsFilterEmpty.text = getString(R.string.friends_filter_empty, ui.query)
            }
            is UiState.Error -> {
                friendsAdapter.submitList(emptyList())
                friendsEmpty.isVisible = false
                friendsSortGroup.isVisible = false
                friendsFilterLayout.isVisible = false
                friendsFilterEmpty.isVisible = true
                friendsFilterEmpty.setText(state.messageRes)
            }
        }
    }

    private fun renderRequests(ui: FriendsViewModel.RequestsUi): Unit = with(binding) {
        incomingAdapter.submitList(ui.incoming)
        outgoingAdapter.submitList(ui.outgoing)
        requestsIncomingHeader.isVisible = ui.incoming.isNotEmpty()
        requestsIncomingList.isVisible = ui.incoming.isNotEmpty()
        requestsOutgoingHeader.isVisible = ui.outgoing.isNotEmpty()
        requestsOutgoingList.isVisible = ui.outgoing.isNotEmpty()
        requestsEmpty.isVisible = ui.isEmpty
        val requestsTab = friendsTabs.getTabAt(FriendsViewModel.TAB_REQUESTS) ?: return@with
        if (ui.incoming.isEmpty()) {
            requestsTab.removeBadge()
        } else {
            requestsTab.orCreateBadge.number = ui.incoming.size
        }
    }

    private fun renderSearch(state: FriendsViewModel.SearchUi): Unit = with(binding) {
        searchProgress.visibility = if (state is FriendsViewModel.SearchUi.Loading) View.VISIBLE else View.INVISIBLE
        when (state) {
            FriendsViewModel.SearchUi.Idle -> {
                searchAdapter.submitList(emptyList())
                searchList.isVisible = false
                showSearchMessage(R.string.friends_search_idle)
            }
            FriendsViewModel.SearchUi.Loading -> Unit // keeps the previous results under the progress bar
            FriendsViewModel.SearchUi.NoResult -> {
                searchAdapter.submitList(emptyList())
                searchList.isVisible = false
                showSearchMessage(R.string.friends_search_empty)
            }
            is FriendsViewModel.SearchUi.Results -> {
                searchAdapter.submitList(state.items)
                searchList.isVisible = true
                searchMessage.isVisible = false
            }
            is FriendsViewModel.SearchUi.Error -> {
                searchAdapter.submitList(emptyList())
                searchList.isVisible = false
                showSearchMessage(state.messageRes)
            }
        }
    }

    private fun showSearchMessage(res: Int) {
        binding.searchMessage.setText(res)
        binding.searchMessage.isVisible = true
    }

    private fun bindFriend(b: ItemFriendBinding, item: FriendItem) {
        val ctx = b.root.context
        b.name.text = item.displayName.ifBlank { item.username }
        b.username.text = ctx.getString(R.string.friends_username, item.username)
        bindAvatar(b.avatar, b.avatarInitial, item.avatarUrl, item.displayName, item.username)
        val now = System.currentTimeMillis()
        val last = item.lastActiveAt
        b.activity.text = if (last == null) ctx.getString(R.string.friends_ago_unknown) else agoText(now, last)
        val colorAttr = if (FriendsLogic.isRecentActivity(now, last)) R.attr.colorAccentAmber else R.attr.colorTextSecondary
        b.activity.setTextColor(MaterialColors.getColor(b.activity, colorAttr))
    }

    private fun bindRequest(b: ItemFriendRequestBinding, item: FriendRequestItem, incoming: Boolean) {
        val ctx = b.root.context
        b.name.text = item.displayName.ifBlank { item.username }
        b.username.text = ctx.getString(R.string.friends_username, item.username)
        bindAvatar(b.avatar, b.avatarInitial, item.avatarUrl, item.displayName, item.username)
        val date = DateFormats.formatDateTime(item.updatedAt)
        if (incoming) {
            b.meta.text = ctx.getString(R.string.friends_request_received_on, date)
            b.primaryAction.setText(R.string.friends_action_accept)
            b.primaryAction.setOnClickListener { viewModel.accept(item) }
            b.secondaryAction.isVisible = true
            b.secondaryAction.setText(R.string.friends_action_decline)
            b.secondaryAction.setOnClickListener { viewModel.decline(item) }
        } else {
            b.meta.text = ctx.getString(R.string.friends_request_sent_on, date)
            b.primaryAction.setText(R.string.friends_action_cancel)
            b.primaryAction.setOnClickListener { viewModel.cancel(item) }
            b.secondaryAction.isVisible = false
            b.secondaryAction.setOnClickListener(null)
        }
    }

    private fun bindSearchResult(b: ItemUserSearchBinding, item: UserSearchItem) {
        val ctx = b.root.context
        b.name.text = item.displayName.ifBlank { item.username }
        b.username.text = ctx.getString(R.string.friends_username, item.username)
        bindAvatar(b.avatar, b.avatarInitial, item.avatarUrl, item.displayName, item.username)
        val action = FriendsLogic.actionFor(item.relation)
        b.action.setText(
            when (action) {
                FriendsLogic.SearchAction.ADD -> R.string.friends_action_add
                FriendsLogic.SearchAction.SENT -> R.string.friends_action_sent
                FriendsLogic.SearchAction.ACCEPT -> R.string.friends_action_accept
                FriendsLogic.SearchAction.FRIEND -> R.string.friends_action_friend
            },
        )
        b.action.isEnabled = action.enabled
        b.action.setOnClickListener { viewModel.onSearchAction(item) }
    }

    private fun bindAvatar(image: ImageView, initial: TextView, url: String?, name: String, username: String) {
        image.contentDescription = getString(R.string.friends_avatar_description, name.ifBlank { username })
        if (url.isNullOrBlank()) {
            image.setImageDrawable(null)
            initial.text = FriendsLogic.initialOf(name, username)
            initial.isVisible = true
        } else {
            initial.isVisible = false
            image.load(url)
        }
    }

    private fun agoText(now: Long, then: Long): String = when (val ago = DateFormats.ago(now, then)) {
        DateFormats.Ago.JustNow -> getString(R.string.friends_ago_just_now)
        is DateFormats.Ago.Minutes -> resources.getQuantityString(R.plurals.friends_ago_minutes, ago.n, ago.n)
        is DateFormats.Ago.Hours -> resources.getQuantityString(R.plurals.friends_ago_hours, ago.n, ago.n)
        is DateFormats.Ago.Days -> resources.getQuantityString(R.plurals.friends_ago_days, ago.n, ago.n)
    }

    private fun openProfile(uid: String) {
        val nav = findNavController()
        // Guard against a double tap firing the action from the next screen.
        if (nav.currentDestination?.id == R.id.friendsFragment) {
            nav.navigate(R.id.action_friends_to_userProfile, bundleOf("uid" to uid))
        }
    }

    private companion object {
        const val REFRESH_MS = 60_000L
    }
}

package tn.cruisetunisie.ui.friends

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.FriendItem
import tn.cruisetunisie.core.FriendSort
import tn.cruisetunisie.core.FriendSorting
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.data.local.entities.FriendshipEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.FriendRepo
import tn.cruisetunisie.data.repo.FriendRequestItem
import tn.cruisetunisie.data.repo.UserSearchItem

/** Friends list, pending requests and username search (SPEC §5.5). Room is the source of truth. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class FriendsViewModel(
    private val repo: FriendRepo,
    private val authRepo: AuthRepo,
) : ViewModel() {

    data class FriendsUi(val items: List<FriendItem>, val query: String, val sort: FriendSort)

    data class RequestsUi(val incoming: List<FriendRequestItem>, val outgoing: List<FriendRequestItem>) {
        val isEmpty: Boolean get() = incoming.isEmpty() && outgoing.isEmpty()
    }

    sealed interface SearchUi {
        data object Idle : SearchUi
        data object Loading : SearchUi
        data object NoResult : SearchUi
        data class Results(val items: List<UserSearchItem>) : SearchUi
        data class Error(@StringRes val messageRes: Int) : SearchUi
    }

    private val myUid: Flow<String> = authRepo.currentSession
        .map { it?.uid }
        .filterNotNull()
        .distinctUntilChanged()

    private val _tab = MutableStateFlow(TAB_FRIENDS)
    val tab: StateFlow<Int> = _tab.asStateFlow()

    private val sort = MutableStateFlow(FriendSort.RECENT_ACTIVITY)
    private val filter = MutableStateFlow("")

    /** Empty = I have no friend at all; Success with an empty list = the filter hides everyone. */
    val friends: StateFlow<UiState<FriendsUi>> =
        combine(myUid.flatMapLatest { repo.observeFriends(it) }, sort, filter) { all, s, q ->
            if (all.isEmpty()) {
                UiState.Empty
            } else {
                UiState.Success(FriendsUi(FriendSorting.sort(FriendSorting.filter(all, q), s), q.trim(), s))
            }
        }
            .catch { emit(UiState.Error(R.string.friends_load_error)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val requests: StateFlow<RequestsUi> = myUid
        .flatMapLatest { uid ->
            combine(repo.observeIncomingRequests(uid), repo.observeOutgoingRequests(uid)) { inc, out ->
                RequestsUi(inc, out)
            }
        }
        .catch { emit(RequestsUi(emptyList(), emptyList())) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RequestsUi(emptyList(), emptyList()))

    private val searchQuery = MutableStateFlow("")
    private val _search = MutableStateFlow<SearchUi>(SearchUi.Idle)
    val search: StateFlow<SearchUi> = _search.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for the Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    /** Ids (friendship or user) with a write in flight: ignores double taps. */
    private val inFlight = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            searchQuery
                .map(FriendsLogic::normalizeQuery)
                .debounce(FriendsLogic.SEARCH_DEBOUNCE_MS)
                .distinctUntilChanged()
                .collectLatest { q -> runSearch(q) }
        }
    }

    fun selectTab(index: Int) { _tab.value = index }

    fun setSort(value: FriendSort) { sort.value = value }

    fun setFilter(value: String) { filter.value = value }

    fun setSearchQuery(value: String) { searchQuery.value = value }

    private suspend fun runSearch(q: String) {
        if (!FriendsLogic.isSearchable(q)) {
            _search.value = SearchUi.Idle
            return
        }
        val uid = currentUid() ?: return
        _search.value = SearchUi.Loading
        _search.value = when (val r = repo.searchUsers(q, uid)) {
            is Result.Success -> if (r.data.isEmpty()) SearchUi.NoResult else SearchUi.Results(r.data)
            is Result.Failure -> SearchUi.Error(r.messageRes)
        }
    }

    fun onSearchAction(item: UserSearchItem) {
        val action = FriendsLogic.actionFor(item.relation)
        when (action) {
            FriendsLogic.SearchAction.ADD -> write(item.uid, R.string.friends_msg_request_sent, {
                updateSearchItem(item.uid) { it.copy(relation = FriendsLogic.relationAfter(action, it.relation)) }
            }) { uid -> repo.sendRequest(uid, item.uid) }
            FriendsLogic.SearchAction.ACCEPT -> write(item.uid, R.string.friends_msg_accepted, {
                updateSearchItem(item.uid) { it.copy(relation = FriendsLogic.relationAfter(action, it.relation)) }
            }) { uid -> repo.acceptRequest(FriendshipEntity.idFor(uid, item.uid)) }
            FriendsLogic.SearchAction.SENT, FriendsLogic.SearchAction.FRIEND -> Unit
        }
    }

    fun accept(request: FriendRequestItem) =
        write(request.friendshipId, R.string.friends_msg_accepted) { repo.acceptRequest(request.friendshipId) }

    fun decline(request: FriendRequestItem) =
        write(request.friendshipId, R.string.friends_msg_declined) { repo.declineRequest(request.friendshipId) }

    fun cancel(request: FriendRequestItem) =
        write(request.friendshipId, R.string.friends_msg_cancelled) { repo.declineRequest(request.friendshipId) }

    /** Every write: banned users are read-only (checked here for an immediate message, and again in the repo). */
    private fun write(
        key: String,
        @StringRes successRes: Int,
        onSuccess: () -> Unit = {},
        block: suspend (myUid: String) -> Result<Unit>,
    ) {
        if (!authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        val uid = currentUid() ?: return
        if (!inFlight.add(key)) return
        viewModelScope.launch {
            try {
                when (val r = block(uid)) {
                    is Result.Success -> {
                        onSuccess()
                        _messages.send(successRes)
                    }
                    is Result.Failure -> _messages.send(r.messageRes)
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private fun updateSearchItem(uid: String, change: (UserSearchItem) -> UserSearchItem) {
        _search.update { state ->
            if (state is SearchUi.Results) {
                SearchUi.Results(state.items.map { if (it.uid == uid) change(it) else it })
            } else {
                state
            }
        }
    }

    private fun currentUid(): String? = authRepo.currentSession.value?.uid

    companion object {
        const val TAB_FRIENDS = 0
        const val TAB_REQUESTS = 1
        const val TAB_SEARCH = 2
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { FriendsViewModel(container.friendRepo, container.authRepo) }
        }
    }
}

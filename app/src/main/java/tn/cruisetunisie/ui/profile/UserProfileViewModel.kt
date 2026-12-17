package tn.cruisetunisie.ui.profile

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.data.local.entities.FriendshipEntity
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.FriendRepo
import tn.cruisetunisie.data.repo.ProfileStats
import tn.cruisetunisie.data.repo.Relation
import tn.cruisetunisie.data.repo.UserRepo

/** Read-only profile of another member, with my relation to them (null relation = it is me). */
data class UserProfileUi(
    val user: UserEntity,
    val stats: ProfileStats,
    val relation: Relation?,
    val friendshipId: String?,
)

/** Profile of another member (SPEC §5.5) with the friend action that matches our relation. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserProfileViewModel(
    private val otherUid: String,
    private val authRepo: AuthRepo,
    private val userRepo: UserRepo,
    private val friendRepo: FriendRepo,
) : ViewModel() {

    private val refreshFailed = MutableStateFlow<Boolean?>(null)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages: Flow<Int> = _messages.receiveAsFlow()

    val state: StateFlow<UiState<UserProfileUi>> = authRepo.currentSession
        .map { it?.uid }
        .distinctUntilChanged()
        .flatMapLatest { me -> if (me == null) flowOf(UiState.Loading) else observe(me) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            refreshFailed.value = null
            refreshFailed.value = userRepo.refreshUser(otherUid) is Result.Failure
        }
    }

    /** Main button: add, cancel my request, or accept theirs. FRIEND is handled by [removeFriend] (confirmed). */
    fun onPrimaryAction() {
        val ui = (state.value as? UiState.Success)?.data ?: return
        val me = authRepo.currentSession.value?.uid ?: return
        when (ui.relation) {
            Relation.NONE -> perform(R.string.profile_friend_request_sent_msg) { friendRepo.sendRequest(me, otherUid) }
            Relation.REQUEST_SENT -> ui.friendshipId?.let { id ->
                perform(R.string.profile_friend_declined_msg) { friendRepo.declineRequest(id) }
            }
            Relation.REQUEST_RECEIVED -> ui.friendshipId?.let { id ->
                perform(R.string.profile_friend_accepted_msg) { friendRepo.acceptRequest(id) }
            }
            Relation.FRIEND, null -> Unit
        }
    }

    fun declineReceived() {
        val id = (state.value as? UiState.Success)?.data?.friendshipId ?: return
        perform(R.string.profile_friend_declined_msg) { friendRepo.declineRequest(id) }
    }

    fun removeFriend() {
        val id = (state.value as? UiState.Success)?.data?.friendshipId ?: return
        perform(R.string.profile_friend_removed_msg) { friendRepo.removeFriend(id) }
    }

    private fun perform(@StringRes successRes: Int, block: suspend () -> Result<Unit>) {
        if (_busy.value) return
        if (!authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        _busy.value = true
        viewModelScope.launch {
            val result = block()
            _busy.value = false
            _messages.send(if (result is Result.Failure) result.messageRes else successRes)
        }
    }

    private fun observe(me: String): Flow<UiState<UserProfileUi>> = combine(
        userRepo.observeUser(otherUid),
        userRepo.observeStats(otherUid),
        friendRepo.observeFriendship(me, otherUid),
        refreshFailed,
    ) { user, stats, friendship: FriendshipEntity?, failed ->
        when {
            user != null -> UiState.Success(
                UserProfileUi(
                    user = user,
                    stats = stats,
                    relation = ProfileRelation.resolve(me, otherUid, friendship?.status, friendship?.requesterId),
                    friendshipId = friendship?.id ?: FriendshipEntity.idFor(me, otherUid),
                ),
            )
            failed == true -> UiState.Error(R.string.profile_user_not_found)
            else -> UiState.Loading
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.FriendRepo
import tn.cruisetunisie.data.repo.ProfileStats
import tn.cruisetunisie.data.repo.UserRepo

/** Everything the "my profile" screen shows. */
data class ProfileUi(
    val user: UserEntity,
    val stats: ProfileStats,
    val pendingRequests: Int,
    val isAdmin: Boolean,
)

sealed interface ProfileEvent {
    data object LoggedOut : ProfileEvent
    data class Message(@StringRes val res: Int) : ProfileEvent
}

/** My profile (SPEC §5.5): Room is the source of truth; a refresh from Firestore runs once on open. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModel(
    private val authRepo: AuthRepo,
    private val userRepo: UserRepo,
    private val friendRepo: FriendRepo,
) : ViewModel() {

    /** null = not tried yet, true = the last refresh failed (only shown when nothing is stored locally). */
    private val refreshFailed = MutableStateFlow<Boolean?>(null)

    private val _loggingOut = MutableStateFlow(false)
    val loggingOut: StateFlow<Boolean> = _loggingOut.asStateFlow()

    private val _events = Channel<ProfileEvent>(Channel.BUFFERED)
    val events: Flow<ProfileEvent> = _events.receiveAsFlow()

    private val myUid: Flow<String?> = authRepo.currentSession.map { it?.uid }.distinctUntilChanged()

    val state: StateFlow<UiState<ProfileUi>> = myUid
        .flatMapLatest { uid -> if (uid == null) flowOf(UiState.Loading) else observeProfile(uid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val uid = myUid.filterNotNull().first()
            refreshFailed.value = null
            refreshFailed.value = userRepo.refreshUser(uid) is Result.Failure
        }
    }

    fun logout() {
        if (_loggingOut.value) return
        _loggingOut.value = true
        viewModelScope.launch {
            try {
                authRepo.logout()
                _events.send(ProfileEvent.LoggedOut)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                _loggingOut.value = false
                _events.send(ProfileEvent.Message(R.string.error_generic))
            }
        }
    }

    private fun observeProfile(uid: String): Flow<UiState<ProfileUi>> = combine(
        userRepo.observeUser(uid),
        userRepo.observeStats(uid),
        friendRepo.observeIncomingRequests(uid).map { it.size },
        refreshFailed,
    ) { user, stats, pending, failed ->
        when {
            user != null -> UiState.Success(
                ProfileUi(
                    user = user,
                    stats = stats,
                    pendingRequests = pending,
                    isAdmin = RolePolicy.canAccessAdmin(user.role),
                ),
            )
            failed == true -> UiState.Error(R.string.profile_load_error)
            else -> UiState.Loading
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

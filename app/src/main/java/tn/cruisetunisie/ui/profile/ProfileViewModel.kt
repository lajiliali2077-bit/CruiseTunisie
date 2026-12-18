package tn.cruisetunisie.ui.profile

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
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
import tn.cruisetunisie.data.sync.SyncStatusRepo

/** Everything the "my profile" screen shows. */
data class ProfileUi(
    val user: UserEntity,
    val stats: ProfileStats,
    val pendingRequests: Int,
    val isAdmin: Boolean,
)

/**
 * Sync indicator state (SPEC §5.8). [nowMs] ticks so "il y a X min" stays fresh while the screen is open.
 * [isSyncing] is true while the one-time sync work is RUNNING or ENQUEUED (ENQUEUED = waiting for network).
 */
data class SyncUi(
    val pendingCount: Int,
    val lastSyncAt: Long?,
    val isSyncing: Boolean,
    val online: Boolean,
    val nowMs: Long,
) {
    val upToDate: Boolean get() = pendingCount == 0

    /** Spinner only while a push can really happen; offline the work just waits in ENQUEUED. */
    val showProgress: Boolean get() = isSyncing && online

    /** Pending changes and no network: tell the user they will leave on their own later. */
    val showOffline: Boolean get() = !online && pendingCount > 0
}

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
    private val syncStatus: SyncStatusRepo,
    online: Flow<Boolean>,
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

    private val ticker: Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(TICK_MS)
        }
    }

    /** null until every source has emitted once (the section stays hidden meanwhile). */
    val sync: StateFlow<SyncUi?> = combine(
        syncStatus.pendingCount,
        syncStatus.lastSyncAt,
        syncStatus.isSyncing,
        online,
        ticker,
    ) { pending, last, syncing, isOnline, now ->
        SyncUi(pending, last, syncing, isOnline, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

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

    /** "Synchroniser maintenant": pushes the queue and pulls fresh data (best effort, see SyncStatusRepo). */
    fun syncNow() {
        syncStatus.syncNow()
        if (sync.value?.online == false) {
            viewModelScope.launch { _events.send(ProfileEvent.Message(R.string.sync_offline_message)) }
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
        const val TICK_MS = 30_000L
    }
}

/** Live "is a network with internet available" signal (ACCESS_NETWORK_STATE is declared in the manifest). */
fun networkAvailableFlow(context: Context): Flow<Boolean> = callbackFlow {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    if (cm == null) {
        trySend(true)
        awaitClose { }
        return@callbackFlow
    }

    fun current(): Boolean = cm.getNetworkCapabilities(cm.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            trySend(true)
        }

        override fun onLost(network: Network) {
            trySend(current())
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            trySend(networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        }
    }
    trySend(current())
    cm.registerDefaultNetworkCallback(callback)
    awaitClose { cm.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()

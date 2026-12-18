package tn.cruisetunisie.ui.events.detail

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.dao.EventDao
import tn.cruisetunisie.data.local.dao.UserDao
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.EventRepo
import tn.cruisetunisie.data.repo.Session

/**
 * Event detail (SPEC §5.3). Room is the single source of truth: the screen observes the event and
 * the known participant profiles; actions go through [EventRepo] (Firestore + Room, offline queue).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventDetailViewModel(
    private val eventId: String,
    private val eventRepo: EventRepo,
    private val authRepo: AuthRepo,
    private val eventDao: EventDao,
    private val userDao: UserDao,
    units: Flow<Units>,
) : ViewModel() {

    /** One participant whose profile is in Room. */
    data class ParticipantRow(
        val uid: String,
        val name: String,
        val avatarUrl: String?,
        val isOrganizer: Boolean,
        val isMe: Boolean,
    )

    /** [loaded] = Room answered at least once (a null event then means "not found"). */
    data class DetailUi(
        val loaded: Boolean = false,
        val event: EventEntity? = null,
        val session: Session? = null,
        val participants: List<ParticipantRow> = emptyList(),
        val units: Units = Units.KM,
        /** True while the event, missing from Room, is fetched from the server (deep link, notification). */
        val fetching: Boolean = false,
        /** French message of the failed fetch; the screen then offers « Réessayer ». */
        @StringRes val fetchError: Int? = null,
    ) {
        val myUid: String? get() = session?.uid
        val role: Role? get() = session?.role
        val banned: Boolean get() = session?.banned == true
        val isOrganizer: Boolean get() = event != null && myUid != null && event.organizerId == myUid

        /** Participants without a known profile, shown as « et N autres ». */
        val unknownCount: Int get() = ((event?.participantIds?.size ?: 0) - participants.size).coerceAtLeast(0)
    }

    private val fetching = MutableStateFlow(true)
    private val fetchError = MutableStateFlow<Int?>(null)

    private val _busy = MutableStateFlow(false)
    /** True while a join/leave/cancel/hide/start request runs (buttons disabled). */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for a Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val eventFlow: Flow<EventEntity?> = eventRepo.observeEvent(eventId)

    private val participantsFlow: Flow<List<UserEntity>> = eventFlow
        .map { it?.participantIds.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { ids -> if (ids.isEmpty()) flowOf(emptyList()) else userDao.observeByIds(ids) }

    val ui: StateFlow<DetailUi> = combine(
        eventFlow,
        authRepo.currentSession,
        participantsFlow,
        units,
    ) { event, session, users, unit ->
        val rows = if (event == null) emptyList() else users
            .filter { it.uid in event.participantIds }
            .map { u ->
                ParticipantRow(
                    uid = u.uid,
                    name = u.displayName.ifBlank { u.username },
                    avatarUrl = u.avatarUrl,
                    isOrganizer = u.uid == event.organizerId,
                    isMe = u.uid == session?.uid,
                )
            }
            // Organizer first, then me, then alphabetical (already sorted by Room).
            .sortedWith(compareByDescending<ParticipantRow> { it.isOrganizer }.thenByDescending { it.isMe })
        DetailUi(loaded = true, event = event, session = session, participants = rows, units = unit)
    }
        .combine(fetching) { ui, f -> ui.copy(fetching = f) }
        .combine(fetchError) { ui, e -> ui.copy(fetchError = e) }
        .catch { emit(DetailUi(loaded = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailUi())

    init {
        fetchIfMissing()
    }

    /** « Réessayer » of the error state. */
    fun retry() {
        if (!fetching.value) fetchIfMissing()
    }

    /** Opened from a deep link or a notification: the event may not be in Room yet. */
    private fun fetchIfMissing() {
        fetching.value = true
        fetchError.value = null
        viewModelScope.launch {
            try {
                if (eventDao.getById(eventId) == null) {
                    fetchError.value = (eventRepo.refresh() as? Result.Failure)?.messageRes
                }
            } finally {
                fetching.value = false
            }
        }
    }

    fun join() = runAction(requiresWrite = true, successRes = R.string.event_detail_joined) { eventRepo.join(eventId) }

    fun leave() = runAction(requiresWrite = true, successRes = R.string.event_detail_left) { eventRepo.leave(eventId) }

    /** Organizer or admin (an admin may act even on another user's event). */
    fun cancel() = runAction(requiresWrite = !isAdmin(), successRes = R.string.event_detail_cancelled_done) {
        eventRepo.cancel(eventId)
    }

    fun setHidden(hidden: Boolean) = runAction(
        requiresWrite = false,
        successRes = if (hidden) R.string.event_detail_hidden_done else R.string.event_detail_shown_done,
    ) { eventRepo.setHidden(eventId, hidden) }

    /** The organizer launches the SORTIE (status ONGOING); the live screen comes in Phase 6. */
    fun start() = runAction(requiresWrite = true, successRes = R.string.event_detail_started) {
        eventRepo.setStatus(eventId, EventStatus.ONGOING)
    }

    private fun isAdmin(): Boolean = authRepo.currentSession.value?.role == Role.ADMIN

    private fun runAction(
        requiresWrite: Boolean,
        @StringRes successRes: Int,
        block: suspend () -> Result<Unit>,
    ) {
        if (_busy.value) return
        if (requiresWrite && !authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        viewModelScope.launch {
            _busy.value = true
            try {
                when (val r = block()) {
                    is Result.Success -> _messages.send(successRes)
                    is Result.Failure -> _messages.send(r.messageRes)
                }
            } finally {
                _busy.value = false
            }
        }
    }

    class Factory(private val container: AppContainer, private val eventId: String) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EventDetailViewModel::class.java)) {
                "Unknown ViewModel ${modelClass.name}"
            }
            val vm = EventDetailViewModel(
                eventId = eventId,
                eventRepo = container.eventRepo,
                authRepo = container.authRepo,
                eventDao = container.db.eventDao(),
                userDao = container.db.userDao(),
                units = container.prefs.settings.map { it.units }.distinctUntilChanged(),
            )
            return modelClass.cast(vm)!!
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

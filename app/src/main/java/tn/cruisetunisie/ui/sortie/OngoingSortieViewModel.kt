package tn.cruisetunisie.ui.sortie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.GeoUtils
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.SortieProgress
import tn.cruisetunisie.core.Stop
import tn.cruisetunisie.data.local.Settings
import tn.cruisetunisie.data.local.dao.EventDao
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.FriendLocationEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.EventRepo
import tn.cruisetunisie.data.repo.Session
import tn.cruisetunisie.service.CruiseForegroundService.SortieSession

/**
 * Ongoing sortie screen (SPEC §5.3). Combines the event (Room), my session, the tracking session of
 * the foreground service and the visible positions (Room, filtered to this sortie's participants).
 */
class OngoingSortieViewModel(
    private val eventId: String,
    private val eventRepo: EventRepo,
    private val authRepo: AuthRepo,
    private val eventDao: EventDao,
    tracking: Flow<SortieSession?>,
    locations: Flow<List<FriendLocationEntity>>,
    settings: Flow<Settings>,
) : ViewModel() {

    data class SortieUi(
        val loaded: Boolean = false,
        val event: EventEntity? = null,
        val session: Session? = null,
        /** Tracking session of this event on this device, null when not tracking it. */
        val tracking: SortieSession? = null,
        val participants: List<FriendLocationEntity> = emptyList(),
        val settings: Settings = Settings(),
    ) {
        val stops: List<Stop> get() = event?.let { SortieProgress.stopsOf(it) }.orEmpty()
        val reached: Set<Int> get() = tracking?.reached.orEmpty()
        val myPosition: LatLng? get() = tracking?.lastFix
        val isOrganizer: Boolean get() = event != null && session != null && event.organizerId == session.uid
        val isParticipant: Boolean get() = event != null && session != null && session.uid in event.participantIds
        val isOngoing: Boolean get() = event?.status == EventStatus.ONGOING
        val canTrack: Boolean get() = isOngoing && (isOrganizer || isParticipant) && session?.banned != true

        /** First stop not reached yet (stops are ordered), null when all are reached or there is none. */
        val nextStopIndex: Int? get() = stops.indices.firstOrNull { it !in reached }

        /** Meters from my last fix to the next stop, null without a fix. */
        val nextStopMeters: Double? get() {
            val index = nextStopIndex ?: return null
            val me = myPosition ?: return null
            return GeoUtils.distanceMeters(me, stops[index].point)
        }
    }

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for a Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val eventFlow = eventRepo.observeEvent(eventId)

    val ui: StateFlow<SortieUi> = combine(
        eventFlow,
        authRepo.currentSession,
        tracking.map { s -> s?.takeIf { it.eventId == eventId } }.distinctUntilChanged(),
        locations,
        settings,
    ) { event, session, track, positions, prefs ->
        val ids = event?.participantIds.orEmpty().toSet() + listOfNotNull(event?.organizerId)
        SortieUi(
            loaded = true,
            event = event,
            session = session,
            tracking = track,
            participants = positions.filter { it.uid in ids && it.uid != session?.uid },
            settings = prefs,
        )
    }
        .catch { emit(SortieUi(loaded = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SortieUi())

    init {
        // Opened from the notification deep link: the event may not be in Room yet.
        viewModelScope.launch { if (eventDao.getById(eventId) == null) eventRepo.refresh() }
    }

    /**
     * Organizer: the event goes DONE (Firestore + Room); the service stops itself when it sees the
     * status, [onDone] stops it right away on this device. Participants just stop tracking.
     */
    fun finish(onDone: () -> Unit) {
        val state = ui.value
        if (!state.isOrganizer) {
            onDone()
            _messages.trySend(R.string.sortie_tracking_stopped)
            return
        }
        if (_busy.value) return
        if (!authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        viewModelScope.launch {
            _busy.value = true
            try {
                when (val r = eventRepo.setStatus(eventId, EventStatus.DONE)) {
                    is Result.Success -> {
                        onDone()
                        _messages.send(R.string.sortie_finished_done)
                    }
                    is Result.Failure -> _messages.send(r.messageRes)
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun message(res: Int) {
        _messages.trySend(res)
    }

    class Factory(
        private val container: AppContainer,
        private val eventId: String,
        private val tracking: Flow<SortieSession?>,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(OngoingSortieViewModel::class.java)) {
                "Unknown ViewModel ${modelClass.name}"
            }
            val vm = OngoingSortieViewModel(
                eventId = eventId,
                eventRepo = container.eventRepo,
                authRepo = container.authRepo,
                eventDao = container.db.eventDao(),
                tracking = tracking,
                locations = container.locationRepo.observeVisibleLocations(),
                settings = container.prefs.settings,
            )
            return modelClass.cast(vm)!!
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

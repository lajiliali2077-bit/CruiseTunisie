package tn.cruisetunisie.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.EventListItem
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.Settings
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.location.LatLngFix
import tn.cruisetunisie.data.repo.Session

/**
 * Map screen state (SPEC §5.4): visible friends / group co-members from Room (fed by the Firestore
 * listener on `locations`), nearby events within the radius from settings, ghost mode, my position.
 * The Fragment feeds [onFix] with foreground location updates (every 60 s while STARTED).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModel(private val container: AppContainer) : ViewModel() {

    /** What the bottom card shows. */
    sealed interface Selection {
        data class Person(val uid: String) : Selection
        data class Event(val id: String) : Selection
    }

    data class MapUi(
        val myUid: String? = null,
        val me: LatLng? = null,
        val people: List<PersonPin> = emptyList(),
        val events: List<EventListItem> = emptyList(),
        val ghost: Boolean = false,
        val radiusKm: Int = 50,
        val selection: Selection? = null,
        val nowMs: Long = System.currentTimeMillis(),
    ) {
        val selectedPerson: PersonPin?
            get() = (selection as? Selection.Person)?.let { s -> people.firstOrNull { it.location.uid == s.uid } }
        val selectedEvent: EventListItem?
            get() = (selection as? Selection.Event)?.let { s -> events.firstOrNull { it.event.id == s.id } }
    }

    private val myPosition = MutableStateFlow<LatLng?>(null)
    private val selection = MutableStateFlow<Selection?>(null)

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for a Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    /** Ticks every 30 s so "il y a X min" and the stale dimming stay current. */
    private val clock: Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(CLOCK_MS)
        }
    }

    private val session: Flow<Session?> = container.authRepo.session

    private val friendUids: Flow<Set<String>> = session.flatMapLatest { s ->
        if (s == null) {
            flowOf(emptySet())
        } else {
            container.db.friendshipDao().observeForUser(s.uid).map { list ->
                list.filter { it.status == FriendStatus.ACCEPTED }
                    .map { if (it.userA == s.uid) it.userB else it.userA }
                    .toSet()
            }
        }
    }.distinctUntilChanged()

    private val myGroupIds: Flow<Set<String>> = session.flatMapLatest { s ->
        if (s == null) flowOf(emptySet())
        else container.groupRepo.observeMyGroups(s.uid).map { groups -> groups.map { it.id }.toSet() }
    }.distinctUntilChanged()

    private data class Inputs(
        val session: Session?,
        val settings: Settings,
        val me: LatLng?,
        val friendUids: Set<String>,
        val groupIds: Set<String>,
    )

    private val inputs: Flow<Inputs> = combine(
        session,
        container.prefs.settings,
        myPosition,
        friendUids,
        myGroupIds,
    ) { s, settings, me, friends, groups -> Inputs(s, settings, me, friends, groups) }

    val ui: StateFlow<MapUi> = combine(
        inputs,
        container.locationRepo.observeVisibleLocations(),
        container.eventRepo.observeVisibleEvents(),
        selection,
        clock,
    ) { input, locations, events, sel, now ->
        val uid = input.session?.uid
        MapUi(
            myUid = uid,
            me = input.me,
            people = MapLogic.pins(locations, input.friendUids, uid, now),
            events = MapLogic.nearbyEvents(
                events = events,
                me = input.me,
                radiusKm = input.settings.radiusKm,
                myUid = uid,
                myGroupIds = input.groupIds,
                isAdmin = input.session?.role == Role.ADMIN,
                nowMs = now,
            ),
            ghost = input.settings.ghostMode,
            radiusKm = input.settings.radiusKm,
            selection = sel,
            nowMs = now,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MapUi())

    /** Initial position from Play services' cache (no GPS fix), before the first live update. */
    fun onLastKnown(point: LatLng?) {
        if (point != null && myPosition.value == null) myPosition.value = point
    }

    /** A foreground location update: moves my dot and shares it (unless ghost mode or banned). */
    fun onFix(fix: LatLngFix) {
        myPosition.value = fix.point
        viewModelScope.launch {
            val s = container.authRepo.currentSession.value ?: return@launch
            if (s.banned) return@launch
            if (container.prefs.settings.first().ghostMode) return@launch
            // Failures (offline, rules) are silent: the next fix retries in 60 s.
            container.locationRepo.publish(fix)
        }
    }

    fun select(value: Selection?) {
        selection.value = value
    }

    fun setGhost(on: Boolean) {
        viewModelScope.launch {
            if (on) {
                when (val r = container.locationRepo.goGhost()) {
                    is Result.Success -> _messages.trySend(R.string.map_ghost_on)
                    is Result.Failure -> _messages.trySend(r.messageRes)
                }
            } else {
                container.locationRepo.leaveGhost()
                _messages.trySend(R.string.map_ghost_off)
                // Share right away instead of waiting for the next 60 s fix.
                myPosition.value?.let { onFix(LatLngFix(it, null, System.currentTimeMillis())) }
            }
        }
    }

    fun setRadius(km: Int) {
        viewModelScope.launch { container.prefs.setRadiusKm(MapLogic.clampRadius(km)) }
    }

    /** Last known position of me, for the recenter button. */
    val myPositionNow: StateFlow<LatLng?> = myPosition.asStateFlow()

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MapViewModel::class.java)) { "Unknown ViewModel ${modelClass.name}" }
            return modelClass.cast(MapViewModel(container))!!
        }
    }

    private companion object {
        const val CLOCK_MS = 30_000L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

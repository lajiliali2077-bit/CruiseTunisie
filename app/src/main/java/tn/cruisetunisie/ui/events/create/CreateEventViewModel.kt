package tn.cruisetunisie.ui.events.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.EventDraft
import tn.cruisetunisie.core.EventError
import tn.cruisetunisie.core.EventValidator
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.data.location.LastKnownLocation

/**
 * Rendering state of the wizard. The draft itself lives in [CreateEventViewModel.draft] (mutable, survives
 * rotation); [revision] changes every time the draft changes so the screen re-renders.
 */
data class CreateEventUi(
    val step: EventValidator.Step = EventValidator.Step.TYPE,
    val revision: Int = 0,
    val errors: List<EventError> = emptyList(),
    val placeMode: PlaceMode = PlaceMode.MEETING,
    val routing: Boolean = false,
    val publishing: Boolean = false,
    val banned: Boolean = false,
)

/**
 * Event creation wizard (SPEC §5.3): type, details, date, places (OSRM route for a SORTIE), visibility, capacity.
 * Each step is checked by [EventValidator.validateStep] before moving on; publishing re-checks everything.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CreateEventViewModel(private val container: AppContainer) : ViewModel() {

    private val authRepo get() = container.authRepo

    /** The event being built. Mutated only through this ViewModel. */
    val draft = EventDraft()

    /** Picker parts kept separately until both are chosen (date as UTC midnight, local hour/minute). */
    var dateUtcMs: Long? = null
        private set
    var hour: Int? = null
        private set
    var minute: Int? = null
        private set

    /** Last map camera, restored after rotation. */
    var mapCenter: LatLng? = null
    var mapZoom: Double = DEFAULT_ZOOM

    private var locateRequested = false
    private var routeJob: Job? = null

    private val _state = MutableStateFlow(CreateEventUi(banned = !authRepo.canWrite()))
    val state: StateFlow<CreateEventUi> = _state.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _created = Channel<String>(Channel.BUFFERED)
    /** Emits the id of the published event once, to open its detail screen. */
    val created: Flow<String> = _created.receiveAsFlow()

    private val _centerOn = Channel<LatLng>(Channel.CONFLATED)
    /** Asks the map to move (last known location found). */
    val centerOn: Flow<LatLng> = _centerOn.receiveAsFlow()

    /** Groups I belong to, for the "Mes groupes" visibility. */
    val myGroups: StateFlow<List<GroupEntity>> = authRepo.currentSession
        .map { it?.uid }
        .distinctUntilChanged()
        .flatMapLatest { uid -> if (uid == null) flowOf(emptyList<GroupEntity>()) else container.groupRepo.observeMyGroups(uid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    // ---- Step 1: type ----------------------------------------------------------------------------------------

    fun setType(type: EventType) {
        if (draft.type == type) return
        val hadRoute = draft.waypoints.isNotEmpty() || draft.destination != null
        draft.type = type
        if (type == EventType.CAR_MEET) {
            // A car meet is a single point: drop what only a sortie can have.
            routeJob?.cancel()
            draft.waypoints.clear()
            draft.destination = null
            draft.route = null
            _state.update { it.copy(routing = false, placeMode = PlaceMode.MEETING) }
            if (hadRoute) _messages.trySend(R.string.create_event_type_changed)
        }
        changed(EventError.TYPE_REQUIRED, EventError.CAR_MEET_HAS_ROUTE, EventError.DESTINATION_REQUIRED)
    }

    // ---- Step 2: details -------------------------------------------------------------------------------------

    fun setTitle(text: String) {
        if (draft.title == text) return
        draft.title = text
        changed(EventError.TITLE_REQUIRED, EventError.TITLE_TOO_LONG)
    }

    fun setDescription(text: String) {
        if (draft.description == text) return
        draft.description = text
        changed(EventError.DESCRIPTION_TOO_LONG)
    }

    fun setOrganizerPhone(text: String) {
        if (draft.organizerPhone == text) return
        draft.organizerPhone = text
        changed(EventError.PHONE_INVALID)
    }

    // ---- Step 3: date and time -------------------------------------------------------------------------------

    fun setDate(utcMs: Long) {
        dateUtcMs = utcMs
        updateStartAt()
    }

    fun setTime(h: Int, m: Int) {
        hour = h
        minute = m
        updateStartAt()
    }

    private fun updateStartAt() {
        val d = dateUtcMs
        val h = hour
        val m = minute
        draft.startAt = if (d != null && h != null && m != null) CreateEventRules.composeStartAt(d, h, m) else null
        changed(EventError.DATE_REQUIRED, EventError.DATE_IN_PAST)
    }

    // ---- Step 4: places --------------------------------------------------------------------------------------

    fun setPlaceMode(mode: PlaceMode) = _state.update { it.copy(placeMode = mode) }

    /** The mode a long press applies right now (always MEETING for a car meet). */
    fun effectiveMode(): PlaceMode =
        if (draft.type == EventType.CAR_MEET) PlaceMode.MEETING else _state.value.placeMode

    /** Places a named point (after the naming dialog), then recomputes the route of a sortie. */
    fun placePoint(mode: PlaceMode, lat: Double, lng: Double, label: String, kind: WaypointKind) {
        val isMeet = draft.type == EventType.CAR_MEET
        var nextMode = _state.value.placeMode
        when (if (isMeet) PlaceMode.MEETING else mode) {
            PlaceMode.MEETING -> {
                draft.meeting = EventValidator.meetingAt(lat, lng, label)
                if (!isMeet && draft.destination == null) nextMode = PlaceMode.DESTINATION
            }
            PlaceMode.STOP -> draft.waypoints.add(Waypoint(lat, lng, label, kind))
            PlaceMode.DESTINATION -> {
                draft.destination = Waypoint(lat, lng, label, WaypointKind.MEET)
                nextMode = PlaceMode.STOP
            }
        }
        _state.update { it.copy(placeMode = nextMode) }
        changed(EventError.MEETING_REQUIRED, EventError.DESTINATION_REQUIRED, EventError.CAR_MEET_HAS_ROUTE)
        recomputeRoute()
    }

    fun removeStop(index: Int) {
        if (index !in draft.waypoints.indices) return
        draft.waypoints.removeAt(index)
        changed()
        recomputeRoute()
    }

    /** New order after a drag in the stops list. */
    fun reorderStops(newOrder: List<Waypoint>) {
        if (newOrder == draft.waypoints) return
        draft.waypoints.clear()
        draft.waypoints.addAll(newOrder)
        changed()
        recomputeRoute()
    }

    /** Centers the map on the last known location once, if no point is placed yet (null without permission). */
    fun requestInitialCenter() {
        if (locateRequested || draft.meeting != null || mapCenter != null) return
        locateRequested = true
        viewModelScope.launch {
            val here = try {
                LastKnownLocation.get(container.appContext)
            } catch (_: SecurityException) {
                null
            }
            if (here != null && draft.meeting == null) {
                mapCenter = here
                _centerOn.trySend(here)
            }
        }
    }

    /** OSRM route meeting -> stops -> destination; straight lines when OSRM fails (offline). */
    private fun recomputeRoute() {
        routeJob?.cancel()
        draft.route = null
        if (draft.type != EventType.SORTIE || draft.meeting == null || draft.destination == null) {
            _state.update { it.copy(routing = false, revision = it.revision + 1) }
            return
        }
        val points = EventValidator.routePoints(draft)
        _state.update { it.copy(routing = true, revision = it.revision + 1) }
        routeJob = viewModelScope.launch {
            val route = when (val result = container.osrmApi.route(points)) {
                is Result.Success -> result.data
                is Result.Failure -> container.osrmApi.straightLineFallback(points)
            }
            draft.route = route
            _state.update { it.copy(routing = false, revision = it.revision + 1) }
        }
    }

    // ---- Step 5: visibility ----------------------------------------------------------------------------------

    fun setVisibility(visibility: Visibility) {
        if (draft.visibility == visibility) return
        draft.visibility = visibility
        changed(EventError.GROUPS_REQUIRED)
    }

    fun setGroupChecked(groupId: String, checked: Boolean) {
        val changedSet = if (checked) draft.groupIds.add(groupId) else draft.groupIds.remove(groupId)
        if (changedSet) changed(EventError.GROUPS_REQUIRED)
    }

    // ---- Step 6: capacity ------------------------------------------------------------------------------------

    fun setCapacity(capacity: Int) {
        if (draft.capacity == capacity) return
        draft.capacity = capacity
        changed(EventError.CAPACITY_RANGE)
    }

    // ---- Navigation between steps ----------------------------------------------------------------------------

    /** Validates the current step and moves on; on the last step, publishes. */
    fun next() {
        val ui = _state.value
        if (ui.publishing) return
        val errors = EventValidator.validateStep(ui.step, draft, System.currentTimeMillis())
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors) }
            return
        }
        if (ui.step == EventValidator.Step.PLACES && ui.routing) {
            _messages.trySend(R.string.create_event_error_wait_route)
            return
        }
        val nextIndex = ui.step.ordinal + 1
        if (nextIndex >= EventValidator.Step.entries.size) {
            publish()
        } else {
            _state.update { it.copy(step = EventValidator.Step.entries[nextIndex], errors = emptyList()) }
        }
    }

    /** Goes back one step. Returns false on the first step (the screen then closes). */
    fun back(): Boolean {
        val ui = _state.value
        if (ui.step.ordinal == 0 || ui.publishing) return ui.publishing
        _state.update { it.copy(step = EventValidator.Step.entries[ui.step.ordinal - 1], errors = emptyList()) }
        return true
    }

    private fun publish() {
        if (!authRepo.canWrite()) {
            _state.update { it.copy(banned = true) }
            _messages.trySend(R.string.error_banned)
            return
        }
        val now = System.currentTimeMillis()
        val all = EventValidator.validateAll(draft, now)
        if (all.isNotEmpty()) {
            // E.g. the departure time passed while the wizard was open: go back to the step to fix.
            val step = CreateEventRules.stepOf(all.first())
            _state.update { it.copy(step = step, errors = all.filter { e -> CreateEventRules.stepOf(e) == step }) }
            return
        }
        if (_state.value.routing) {
            _messages.trySend(R.string.create_event_error_wait_route)
            return
        }
        val uid = authRepo.currentSession.value?.uid
        if (uid == null) {
            _messages.trySend(R.string.create_event_error_session)
            return
        }
        _state.update { it.copy(publishing = true) }
        viewModelScope.launch {
            val organizerName = container.db.userDao().getById(uid)?.displayName.orEmpty()
            val entity = EventValidator.toEntity(
                d = draft,
                id = container.eventRepo.newId(),
                organizerId = uid,
                organizerName = organizerName,
                organizerPhone = draft.organizerPhone,
                nowMs = now,
            )
            when (val result = container.eventRepo.create(entity)) {
                // publishing stays true: the screen navigates away, a second tap must not publish twice.
                is Result.Success -> _created.send(result.data)
                is Result.Failure -> {
                    _state.update { it.copy(publishing = false) }
                    _messages.send(result.messageRes)
                }
            }
        }
    }

    /** Marks the draft as changed and clears the errors the change may have fixed. */
    private fun changed(vararg fixed: EventError) {
        _state.update { it.copy(revision = it.revision + 1, errors = it.errors - fixed.toSet()) }
    }

    companion object {
        /** Tunis city centre, used when no location is known. */
        val TUNIS = LatLng(36.8065, 10.1815)
        const val DEFAULT_ZOOM = 12.0
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** Manual dependency injection for [CreateEventViewModel]. */
class CreateEventViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(CreateEventViewModel::class.java)) {
            "Unknown ViewModel ${modelClass.name}"
        }
        return modelClass.cast(CreateEventViewModel(container))!!
    }
}

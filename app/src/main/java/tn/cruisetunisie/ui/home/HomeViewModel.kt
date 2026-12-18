package tn.cruisetunisie.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.EventFilter
import tn.cruisetunisie.core.EventListItem
import tn.cruisetunisie.core.EventQuery
import tn.cruisetunisie.core.EventSort
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.Settings
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.location.LastKnownLocation
import tn.cruisetunisie.data.repo.Session

/**
 * Home list (SPEC §5.3). Combines the events in Room, my groups, the session, the query typed by the user,
 * my last known position and the settings, then delegates every rule to the pure [EventFilter].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {

    /** Everything the screen renders, computed off the main thread. */
    data class HomeUi(
        val items: List<EventListItem>,
        val query: EventQuery,
        val units: Units,
        val hasLocation: Boolean,
        /** True when Room holds at least one event the user may see before filtering (drives the empty text). */
        val hasAnyEvent: Boolean,
        val activeFilters: Int,
    )

    private val authRepo get() = container.authRepo
    private val eventRepo get() = container.eventRepo

    private val _query = MutableStateFlow(EventQuery())
    val query: StateFlow<EventQuery> = _query.asStateFlow()

    private val location = MutableStateFlow<LatLng?>(null)

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _refreshError = MutableStateFlow<Int?>(null)
    /** French message of the last failed refresh (null once a refresh succeeds): error state when the list is empty. */
    val refreshError: StateFlow<Int?> = _refreshError.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for the Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    val settings: StateFlow<Settings> =
        container.prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    private val session: Flow<Session?> = authRepo.currentSession

    /** First name for the header greeting (null while unknown). */
    val firstName: StateFlow<String?> = session
        .flatMapLatest { s ->
            if (s == null) flowOf(null) else container.userRepo.observeUser(s.uid).map { HomeLogic.firstName(it?.displayName) }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val myGroupIds: Flow<Set<String>> = session
        .flatMapLatest { s ->
            if (s == null) flowOf(emptySet()) else container.groupRepo.observeMyGroups(s.uid).map { groups -> groups.map { it.id }.toSet() }
        }
        .distinctUntilChanged()

    /** Re-evaluates "past" and "today/this week" once a minute while the screen is visible. */
    private val clock: Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(CLOCK_TICK_MS)
        }
    }

    private data class Inputs(
        val events: List<EventEntity>,
        val groupIds: Set<String>,
        val session: Session?,
        val query: EventQuery,
        val me: LatLng?,
    )

    val ui: StateFlow<HomeUi?> = combine(
        combine(eventRepo.observeVisibleEvents(), myGroupIds, session, _query, location) { e, g, s, q, me -> Inputs(e, g, s, q, me) },
        settings,
        clock,
    ) { inputs, prefs, now -> build(inputs, prefs, now) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    init {
        refresh()
    }

    private fun build(inputs: Inputs, prefs: Settings, now: Long): HomeUi {
        val isAdmin = inputs.session?.role == Role.ADMIN
        val uid = inputs.session?.uid
        val items = EventFilter.apply(
            events = inputs.events,
            query = inputs.query,
            me = inputs.me,
            myUid = uid,
            myGroupIds = inputs.groupIds,
            isAdmin = isAdmin,
            nowMs = now,
        )
        // "Any event at all" = what the default query would show: tells "nothing yet" from "filters too narrow".
        val hasAny = items.isNotEmpty() || EventFilter.apply(
            events = inputs.events,
            query = EventQuery(),
            me = inputs.me,
            myUid = uid,
            myGroupIds = inputs.groupIds,
            isAdmin = isAdmin,
            nowMs = now,
        ).isNotEmpty()
        return HomeUi(
            items = items,
            query = inputs.query,
            units = prefs.units,
            hasLocation = inputs.me != null,
            hasAnyEvent = hasAny,
            activeFilters = HomeLogic.activeFilterCount(inputs.query),
        )
    }

    fun canWrite(): Boolean = authRepo.canWrite()

    fun setText(text: String) = _query.update { if (it.text == text) it else it.copy(text = text) }

    fun setSort(sort: EventSort) {
        _query.update { it.copy(sort = sort) }
        if (sort == EventSort.DISTANCE && location.value == null) {
            _messages.trySend(R.string.home_sort_distance_unavailable)
        }
    }

    /** Applies the filters chosen in the sheet (text and sort are kept). */
    fun applyFilters(filters: EventQuery) = _query.update {
        filters.copy(text = it.text, sort = it.sort, types = HomeLogic.normalizeTypes(filters.types))
    }

    fun resetFilters() = _query.update { HomeLogic.resetFilters(it) }

    /** Called once the location permission is known; without it the distance stays unknown. */
    fun loadLocation() {
        viewModelScope.launch {
            val me = runCatching { LastKnownLocation.get(container.appContext) }.getOrNull()
            if (me != null) location.value = me
        }
    }

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            val result = eventRepo.refresh()
            _refreshError.value = (result as? Result.Failure)?.messageRes
            if (result is Result.Failure) _messages.send(result.messageRes)
            _refreshing.value = false
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(HomeViewModel::class.java)) { "Unknown ViewModel ${modelClass.name}" }
            return modelClass.cast(HomeViewModel(container))!!
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val CLOCK_TICK_MS = 60_000L

        /** The location rationale is shown at most once per app launch (process), never on every tab switch. */
        @Volatile
        var locationAsked: Boolean = false
    }
}

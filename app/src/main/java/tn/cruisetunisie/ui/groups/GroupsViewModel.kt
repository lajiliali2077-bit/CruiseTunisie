package tn.cruisetunisie.ui.groups

import androidx.lifecycle.ViewModel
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.GroupLogic
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.GroupRepo

/**
 * Groups tab (SPEC §5.2): "Mes groupes" from Room, "Découvrir" = public groups filtered with
 * [GroupLogic.search] and sorted with [GroupLogic.sortForDiscovery]. Join by button or invite code.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupsViewModel(
    private val groupRepo: GroupRepo,
    private val authRepo: AuthRepo,
) : ViewModel() {

    /** One list row; [joining] shows the in-progress state of the Join button. */
    data class GroupRow(val group: GroupEntity, val isMember: Boolean, val joining: Boolean)

    /** [hasAny] = false means there is no public group at all (vs. the search hiding everything). */
    data class DiscoverUi(val items: List<GroupRow>, val query: String, val hasAny: Boolean)

    private val myUid: Flow<String?> = authRepo.currentSession.map { it?.uid }.distinctUntilChanged()
    private val query = MutableStateFlow("")
    private val joining = MutableStateFlow<Set<String>>(emptySet())

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for the Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _openGroup = Channel<String>(Channel.BUFFERED)
    /** Group id to open after a successful join. */
    val openGroup: Flow<String> = _openGroup.receiveAsFlow()

    val myGroups: StateFlow<UiState<List<GroupRow>>> = myUid
        .flatMapLatest<String?, UiState<List<GroupRow>>> { uid ->
            if (uid == null) {
                flowOf(UiState.Empty)
            } else {
                groupRepo.observeMyGroups(uid).map { groups ->
                    if (groups.isEmpty()) {
                        UiState.Empty
                    } else {
                        UiState.Success(groups.map { GroupRow(it, isMember = true, joining = false) })
                    }
                }
            }
        }
        .catch { emit(UiState.Error(R.string.groups_load_error)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val discover: StateFlow<DiscoverUi?> =
        combine(groupRepo.observePublicGroups(), query, myUid, joining) { groups, q, uid, busy ->
            val visible = GroupLogic.sortForDiscovery(GroupLogic.search(groups, q))
            DiscoverUi(
                items = visible.map { g ->
                    GroupRow(g, isMember = uid != null && uid in g.memberIds, joining = g.id in busy)
                },
                query = q.trim(),
                hasAny = groups.isNotEmpty(),
            )
        }
            .catch { emit(DiscoverUi(emptyList(), "", hasAny = false)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    init {
        refresh()
    }

    fun setQuery(value: String) {
        query.value = value
    }

    /** Pull-to-refresh: reloads the public groups from Firestore into Room. */
    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            val result = groupRepo.refreshPublicGroups()
            if (result is Result.Failure) _messages.send(result.messageRes)
            _refreshing.value = false
        }
    }

    fun canWrite(): Boolean = authRepo.canWrite()

    fun join(group: GroupEntity) {
        if (!authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        if (group.id in joining.value) return
        joining.update { it + group.id }
        viewModelScope.launch {
            when (val r = groupRepo.joinGroup(group.id)) {
                is Result.Success -> {
                    _messages.send(R.string.groups_joined)
                    _openGroup.send(group.id)
                }
                is Result.Failure -> _messages.send(r.messageRes)
            }
            joining.update { it - group.id }
        }
    }

    /** [rawCode] is already validated by the dialog with [GroupLogic.isValidCode]. */
    fun joinByCode(rawCode: String) {
        if (!authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        val code = GroupLogic.normalizeCode(rawCode)
        viewModelScope.launch {
            when (val r = groupRepo.joinByCode(code)) {
                is Result.Success -> {
                    _messages.send(R.string.groups_joined)
                    _openGroup.send(r.data)
                }
                is Result.Failure -> _messages.send(r.messageRes)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

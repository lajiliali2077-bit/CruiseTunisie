package tn.cruisetunisie.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.GroupLogic
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.dao.EventDao
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.GroupRepo

/**
 * Group detail (SPEC §5.2), shared with its Members and Events tabs (scoped to the detail fragment).
 * Who may do what comes from [RolePolicy] and [GroupLogic]; firestore.rules enforces the same rules.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupDetailViewModel(
    private val groupId: String,
    private val groupRepo: GroupRepo,
    private val authRepo: AuthRepo,
    eventDao: EventDao,
) : ViewModel() {

    /** [loaded] = Room answered at least once (null group then means "not found"). */
    data class DetailUi(
        val loaded: Boolean = false,
        val group: GroupEntity? = null,
        val myUid: String? = null,
        val myRole: GroupRole? = null,
    ) {
        val isMember: Boolean
            get() = myRole != null || (myUid != null && group?.memberIds?.contains(myUid) == true)
    }

    /** One member row with the actions the current user may perform on it. */
    data class MemberRow(
        val member: GroupMemberEntity,
        val isMe: Boolean,
        val canPromote: Boolean,
        val canDemote: Boolean,
        val canRemove: Boolean,
    ) {
        val hasActions: Boolean get() = canPromote || canDemote || canRemove
    }

    private val myUid: Flow<String?> = authRepo.currentSession.map { it?.uid }.distinctUntilChanged()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _left = Channel<Unit>(Channel.BUFFERED)
    /** Emits once after I left the group, so the screen can close. */
    val left: Flow<Unit> = _left.receiveAsFlow()

    val ui: StateFlow<DetailUi> = myUid
        .flatMapLatest { uid ->
            val role: Flow<GroupRole?> = if (uid == null) flowOf(null) else groupRepo.observeMyRole(groupId, uid)
            combine(groupRepo.observeGroup(groupId), role) { group, myRole ->
                DetailUi(loaded = true, group = group, myUid = uid, myRole = myRole)
            }
        }
        .catch { emit(DetailUi(loaded = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailUi())

    val members: StateFlow<List<MemberRow>?> =
        combine(groupRepo.observeMembers(groupId), ui) { list, detail ->
            val canWrite = authRepo.canWrite()
            list.map { m ->
                val isMe = m.uid == detail.myUid
                val manageable = canWrite && !isMe
                MemberRow(
                    member = m,
                    isMe = isMe,
                    canPromote = manageable && RolePolicy.canPromote(detail.myRole) && m.role == GroupRole.MEMBER,
                    canDemote = manageable && RolePolicy.canPromote(detail.myRole) && m.role == GroupRole.MODERATOR,
                    canRemove = manageable && GroupLogic.canRemove(detail.myRole, m.role),
                )
            }
        }
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Events shared with this group, soonest first (EventDao.observeAll is ordered by startAt). */
    val events: StateFlow<List<EventEntity>?> = eventDao.observeAll()
        .map { all -> all.filter { groupId in it.groupIds && !it.hidden } }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** False for the owner: the screen explains why instead of asking for confirmation. */
    fun canLeave(): Boolean = GroupLogic.canLeave(ui.value.myRole)

    fun join() = write(successRes = R.string.groups_joined) { groupRepo.joinGroup(groupId) }

    fun leave() {
        if (!canLeave()) {
            _messages.trySend(R.string.group_error_owner_cannot_leave)
            return
        }
        write(successRes = null, onSuccess = { _left.send(Unit) }) {
            groupRepo.leaveGroup(groupId)
        }
    }

    fun promote(uid: String) =
        write(successRes = R.string.group_member_role_updated) { groupRepo.setMemberRole(groupId, uid, GroupRole.MODERATOR) }

    fun demote(uid: String) =
        write(successRes = R.string.group_member_role_updated) { groupRepo.setMemberRole(groupId, uid, GroupRole.MEMBER) }

    fun remove(uid: String) =
        write(successRes = R.string.group_member_removed) { groupRepo.removeMember(groupId, uid) }

    private fun write(
        successRes: Int?,
        onSuccess: suspend () -> Unit = {},
        block: suspend () -> Result<Unit>,
    ) {
        if (!authRepo.canWrite()) {
            _messages.trySend(R.string.error_banned)
            return
        }
        viewModelScope.launch {
            when (val r = block()) {
                is Result.Success -> {
                    if (successRes != null) _messages.send(successRes)
                    onSuccess()
                }
                is Result.Failure -> _messages.send(r.messageRes)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

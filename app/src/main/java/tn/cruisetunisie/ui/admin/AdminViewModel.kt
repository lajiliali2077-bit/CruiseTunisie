package tn.cruisetunisie.ui.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.AdminLogic
import tn.cruisetunisie.core.ReportTarget
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.core.UserFilter
import tn.cruisetunisie.core.UserSort
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.ReportEntity
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.AdminCounters
import tn.cruisetunisie.data.repo.AdminTarget

/** One line of the report queue: the report, its parsed target kind and the reporter's name when known. */
data class ReportRow(val report: ReportEntity, val target: ReportTarget, val reporterName: String?)

/** One member line: [canBan] = AdminLogic.canBan (false for admins and for myself). */
data class MemberRow(val user: UserEntity, val canBan: Boolean, val isMe: Boolean)

/** Rows of the « Contenus » tab (section headers + items). */
sealed interface ContentRow {
    val key: String

    data class Header(@StringRes val titleRes: Int, val count: Int) : ContentRow {
        override val key: String get() = "h$titleRes"
    }

    data class HiddenPost(val post: PostEntity) : ContentRow {
        override val key: String get() = "hp${post.id}"
    }

    data class PinnedPost(val post: PostEntity) : ContentRow {
        override val key: String get() = "pp${post.id}"
    }

    data class HiddenEvent(val event: EventEntity) : ContentRow {
        override val key: String get() = "he${event.id}"
    }
}

/**
 * Administration screen (SPEC §5.7). Everything comes from Room through [tn.cruisetunisie.data.repo.AdminRepo];
 * the rules (filter, sort, queue order, who may be banned) live in the pure [AdminLogic].
 */
class AdminViewModel(private val container: AppContainer) : ViewModel() {

    data class MembersUi(val rows: List<MemberRow>, val hasAnyUser: Boolean)

    private val adminRepo get() = container.adminRepo
    private val session get() = container.authRepo.currentSession.value

    /** Read once: the screen is closed for anyone who is not ADMIN. */
    val isAdmin: Boolean = session?.role?.let(RolePolicy::canAccessAdmin) == true

    private val _tab = MutableStateFlow(TAB_REPORTS)
    val tab: StateFlow<Int> = _tab.asStateFlow()

    private val _query = MutableStateFlow("")
    private val _filter = MutableStateFlow(UserFilter.ALL)
    private val _sort = MutableStateFlow(UserSort.NAME)

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _loadFailed = MutableStateFlow(false)
    /** True when the last server refresh failed: an empty queue then shows an error, not "nothing to do". */
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for the Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _navigation = Channel<AdminTarget>(Channel.BUFFERED)
    /** One-shot navigation requests (« Ouvrir »). */
    val navigation: Flow<AdminTarget> = _navigation.receiveAsFlow()

    /** Ids of the items with a write in flight: a second tap is ignored. */
    private val inFlight = mutableSetOf<String>()

    val counters: StateFlow<AdminCounters?> = adminRepo.observeCounters()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val reports: StateFlow<UiState<List<ReportRow>>> =
        combine(adminRepo.observeReports(), adminRepo.observeUsers()) { reports, users ->
            val names = users.associate { it.uid to it.displayName.ifBlank { it.username } }
            val rows = AdminLogic.openReports(reports).map {
                ReportRow(it, AdminLogic.targetOf(it.targetType), names[it.reporterId])
            }
            if (rows.isEmpty()) UiState.Empty else UiState.Success(rows)
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val members: StateFlow<UiState<MembersUi>> =
        combine(adminRepo.observeUsers(), _query, _filter, _sort) { users, query, filter, sort ->
            val me = session
            val rows = AdminLogic.filterUsers(users, query, filter, sort).map { user ->
                MemberRow(
                    user = user,
                    canBan = me != null && AdminLogic.canBan(me.role, user, me.uid),
                    isMe = user.uid == me?.uid,
                )
            }
            if (users.isEmpty()) UiState.Empty else UiState.Success(MembersUi(rows, hasAnyUser = true))
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val content: StateFlow<UiState<List<ContentRow>>> =
        combine(container.forumRepo.observeFeed(), container.eventRepo.observeVisibleEvents()) { posts, events ->
            AdminLogic.moderationContent(posts, events)
        }.map { c ->
            if (c.isEmpty) {
                UiState.Empty
            } else {
                val rows = buildList {
                    if (c.hiddenPosts.isNotEmpty()) {
                        add(ContentRow.Header(R.string.admin_section_hidden_posts, c.hiddenPosts.size))
                        c.hiddenPosts.forEach { add(ContentRow.HiddenPost(it)) }
                    }
                    if (c.hiddenEvents.isNotEmpty()) {
                        add(ContentRow.Header(R.string.admin_section_hidden_events, c.hiddenEvents.size))
                        c.hiddenEvents.forEach { add(ContentRow.HiddenEvent(it)) }
                    }
                    if (c.pinnedPosts.isNotEmpty()) {
                        add(ContentRow.Header(R.string.admin_section_pinned_posts, c.pinnedPosts.size))
                        c.pinnedPosts.forEach { add(ContentRow.PinnedPost(it)) }
                    }
                }
                UiState.Success(rows)
            }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    init {
        if (isAdmin) refresh()
    }

    // ---------------------------------------------------------------- inputs

    fun selectTab(index: Int) {
        _tab.value = index
    }

    fun setQuery(text: String) {
        _query.value = text
    }

    fun setFilter(filter: UserFilter) {
        _filter.value = filter
    }

    fun setSort(sort: UserSort) {
        _sort.value = sort
    }

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            val result = adminRepo.refreshAll()
            _loadFailed.value = result is Result.Failure
            _refreshing.value = false
            if (result is Result.Failure) _messages.trySend(result.messageRes)
        }
    }

    // ---------------------------------------------------------------- report queue

    fun open(row: ReportRow) {
        viewModelScope.launch {
            val target = adminRepo.targetOf(row.report)
            if (target == null) _messages.trySend(R.string.admin_report_target_missing)
            else _navigation.trySend(target)
        }
    }

    fun hideContent(row: ReportRow) = launchWrite(row.report.id, R.string.admin_report_resolved) {
        adminRepo.hideReportedContent(row.report)
    }

    fun dismiss(row: ReportRow) = launchWrite(row.report.id, R.string.admin_report_dismissed) {
        adminRepo.resolveReport(row.report.id, AdminLogic.STATUS_DISMISSED)
    }

    // ---------------------------------------------------------------- members

    /** Called after the confirmation dialog. */
    fun setBanned(row: MemberRow, banned: Boolean) =
        launchWrite(row.user.uid, if (banned) R.string.admin_banned_done else R.string.admin_unbanned_done) {
            adminRepo.setBanned(row.user.uid, banned)
        }

    // ---------------------------------------------------------------- content

    fun showPost(post: PostEntity) = launchWrite(post.id, R.string.admin_content_shown) {
        container.forumRepo.setHidden(post.id, false)
    }

    fun unpin(post: PostEntity) = launchWrite(post.id, R.string.admin_content_unpinned) {
        container.forumRepo.setPinned(post.id, false)
    }

    fun showEvent(event: EventEntity) = launchWrite(event.id, R.string.admin_content_shown) {
        container.eventRepo.setHidden(event.id, false)
    }

    // ---------------------------------------------------------------- internals

    private fun launchWrite(key: String, @StringRes successRes: Int, block: suspend () -> Result<Unit>) {
        if (!inFlight.add(key)) return
        viewModelScope.launch {
            try {
                when (val result = block()) {
                    is Result.Success -> _messages.trySend(successRes)
                    is Result.Failure -> _messages.trySend(result.messageRes)
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

    companion object {
        const val TAB_REPORTS = 0
        const val TAB_MEMBERS = 1
        const val TAB_CONTENT = 2
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { AdminViewModel(container) }
        }
    }
}

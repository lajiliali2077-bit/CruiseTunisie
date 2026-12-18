package tn.cruisetunisie.ui.forum

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.FeedQuery
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.core.PostSort
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.repo.Session

/**
 * Forum feed (SPEC §5.6). Combines the posts in Room, the session and the query typed by the user, then delegates
 * every rule (visibility, pinned first, sort, search, tag) to the pure [ForumLogic.apply].
 */
class ForumViewModel(private val container: AppContainer) : ViewModel() {

    /** Everything the screen renders. [hasAnyPost] tells "nothing yet" from "the search is too narrow". */
    data class ForumUi(
        val rows: List<PostRow>,
        val query: FeedQuery,
        val hasAnyPost: Boolean,
    )

    private val authRepo get() = container.authRepo
    private val forumRepo get() = container.forumRepo

    private val _query = MutableStateFlow(FeedQuery())
    val query: StateFlow<FeedQuery> = _query.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _loadFailed = MutableStateFlow(false)
    /** True when the last server refresh failed: with an empty cache the screen shows an error state. */
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot French messages (string resources) for the Snackbar. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    /** Refreshes "il y a X min" once a minute while the screen is visible. */
    private val clock: Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(CLOCK_TICK_MS)
        }
    }

    val ui: StateFlow<ForumUi?> = combine(
        forumRepo.observeFeed(),
        authRepo.currentSession,
        _query,
        clock,
    ) { posts, session, query, now -> build(posts, session, query, now) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    init {
        refresh()
    }

    private fun build(posts: List<PostEntity>, session: Session?, query: FeedQuery, now: Long): ForumUi {
        val isAdmin = session != null && RolePolicy.canAccessAdmin(session.role)
        val uid = session?.uid
        val visible = ForumLogic.apply(posts, query, isAdmin, uid)
        val hasAny = visible.isNotEmpty() || ForumLogic.apply(posts, FeedQuery(), isAdmin, uid).isNotEmpty()
        val rows = visible.map { post ->
            PostRow(
                post = post,
                ago = DateFormats.ago(now, post.createdAt),
                isMine = uid != null && post.authorId == uid,
                isAdmin = isAdmin,
            )
        }
        return ForumUi(rows = rows, query = query, hasAnyPost = hasAny)
    }

    fun canWrite(): Boolean = authRepo.canWrite()

    fun setText(text: String) = _query.update { if (it.text == text) it else it.copy(text = text) }

    fun setSort(sort: PostSort) = _query.update { if (it.sort == sort) it else it.copy(sort = sort) }

    /** null = "Tous". */
    fun setTag(tag: String?) = _query.update { if (it.tag == tag) it else it.copy(tag = tag) }

    /** Clears the search and the tag (the sort is kept). */
    fun resetFilters() = _query.update { it.copy(text = "", tag = null) }

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            val result = forumRepo.refresh()
            _loadFailed.value = result is Result.Failure
            if (result is Result.Failure) _messages.send(result.messageRes)
            _refreshing.value = false
        }
    }

    fun toggleLike(post: PostEntity) {
        if (!guardWrite()) return
        viewModelScope.launch {
            val result = forumRepo.toggleLike(post.id)
            if (result is Result.Failure) _messages.send(result.messageRes)
        }
    }

    fun deletePost(post: PostEntity) {
        viewModelScope.launch {
            when (val result = forumRepo.deletePost(post.id)) {
                is Result.Success -> _messages.send(R.string.forum_deleted)
                is Result.Failure -> _messages.send(result.messageRes)
            }
        }
    }

    fun setPinned(post: PostEntity, pinned: Boolean) {
        viewModelScope.launch {
            when (val result = forumRepo.setPinned(post.id, pinned)) {
                is Result.Success -> _messages.send(if (pinned) R.string.forum_pinned_done else R.string.forum_unpinned_done)
                is Result.Failure -> _messages.send(result.messageRes)
            }
        }
    }

    fun setHidden(post: PostEntity, hidden: Boolean) {
        viewModelScope.launch {
            when (val result = forumRepo.setHidden(post.id, hidden)) {
                is Result.Success -> _messages.send(if (hidden) R.string.forum_hidden_done else R.string.forum_shown_done)
                is Result.Failure -> _messages.send(result.messageRes)
            }
        }
    }

    /** Banned users keep reading the forum but every write is refused with « lecture seule ». */
    fun guardWrite(): Boolean {
        if (authRepo.canWrite()) return true
        _messages.trySend(R.string.error_banned)
        return false
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ForumViewModel::class.java)) { "Unknown ViewModel ${modelClass.name}" }
            return modelClass.cast(ForumViewModel(container))!!
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val CLOCK_TICK_MS = 60_000L
    }
}

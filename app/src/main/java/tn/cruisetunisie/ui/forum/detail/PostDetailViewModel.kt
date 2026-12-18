package tn.cruisetunisie.ui.forum.detail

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
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.core.PostError
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.dao.PostDao
import tn.cruisetunisie.data.local.dao.UserDao
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.ForumRepo
import tn.cruisetunisie.data.repo.Session

/**
 * Post detail (SPEC §5.6). Room is the single source of truth: the screen observes the post, its comments
 * (ForumRepo attaches a Firestore listener while they are collected) and the author's profile. Actions go
 * through [ForumRepo] (optimistic Room write, then Firestore; batches for like and comment counters).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PostDetailViewModel(
    private val postId: String,
    private val forumRepo: ForumRepo,
    private val authRepo: AuthRepo,
    private val postDao: PostDao,
    userDao: UserDao,
) : ViewModel() {

    /** [loaded] = Room answered at least once (a null post then means "deleted or not visible"). */
    data class DetailUi(
        val loaded: Boolean = false,
        val post: PostEntity? = null,
        val session: Session? = null,
        val authorAvatarUrl: String? = null,
        val comments: List<CommentRow> = emptyList(),
        val actions: PostDetailLogic.PostActions = PostDetailLogic.PostActions(),
    ) {
        val banned: Boolean get() = session?.banned == true
    }

    /** One-shot UI events. */
    sealed interface Event {
        data class Message(@StringRes val res: Int, val arg: Int? = null) : Event
        data object CommentSent : Event
        data object PostDeleted : Event
    }

    private val _busy = MutableStateFlow(false)
    /** True while a like, comment or moderation request runs. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _events = Channel<Event>(Channel.BUFFERED)
    val events: Flow<Event> = _events.receiveAsFlow()

    private val postFlow: Flow<PostEntity?> = forumRepo.observePost(postId)
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), replay = 1)

    private val avatarFlow: Flow<String?> = postFlow
        .map { it?.authorId }
        .distinctUntilChanged()
        .flatMapLatest { uid -> if (uid == null) flowOf(null) else userDao.observeById(uid).map { it?.avatarUrl } }

    private val commentsFlow: Flow<List<CommentEntity>> = forumRepo.observeComments(postId)
        .catch { emit(emptyList()) }

    /** True while the first download runs for a post that is not in Room yet (deep link). */
    private val refreshing = MutableStateFlow(true)

    val ui: StateFlow<DetailUi> = combine(
        postFlow,
        authRepo.currentSession,
        avatarFlow,
        commentsFlow,
        refreshing,
    ) { post, session, avatar, comments, isRefreshing ->
        val rows = comments
            .sortedBy { it.createdAt }
            .map { c -> CommentRow(c, PostDetailLogic.commentActions(c, session?.uid, session?.role, session?.banned == true)) }
        DetailUi(
            loaded = post != null || !isRefreshing,
            post = post,
            session = session,
            authorAvatarUrl = avatar,
            comments = rows,
            actions = PostDetailLogic.postActions(post, session?.uid, session?.role, session?.banned == true),
        )
    }
        .catch { emit(DetailUi(loaded = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailUi())

    init {
        // Opened from a deep link (cruisetunisie://post/{id}): the post may not be in Room yet.
        viewModelScope.launch {
            try {
                if (postDao.getById(postId) == null) forumRepo.refresh()
            } finally {
                refreshing.value = false
            }
        }
    }

    fun toggleLike() = run(requiresWrite = true) { forumRepo.toggleLike(postId) }

    /** Validates then sends a comment; the composer is cleared on success only. */
    fun sendComment(text: String) {
        when (ForumLogic.validateComment(text)) {
            PostError.EMPTY -> return
            PostError.TOO_LONG -> {
                _events.trySend(Event.Message(R.string.post_detail_comment_too_long, ForumLogic.COMMENT_MAX))
                return
            }
            null -> Unit
        }
        run(requiresWrite = true, onSuccess = { _events.send(Event.CommentSent) }) {
            forumRepo.addComment(postId, text.trim())
        }
    }

    fun deleteComment(commentId: String) = run(
        requiresWrite = !isAdmin(),
        onSuccess = { _events.send(Event.Message(R.string.post_detail_comment_deleted)) },
    ) { forumRepo.deleteComment(postId, commentId) }

    fun deletePost() = run(
        requiresWrite = !isAdmin(),
        onSuccess = { _events.send(Event.PostDeleted) },
    ) { forumRepo.deletePost(postId) }

    fun setPinned(pinned: Boolean) = run(
        requiresWrite = false,
        onSuccess = {
            _events.send(Event.Message(if (pinned) R.string.post_detail_pinned_done else R.string.post_detail_unpinned_done))
        },
    ) { forumRepo.setPinned(postId, pinned) }

    fun setHidden(hidden: Boolean) = run(
        requiresWrite = false,
        onSuccess = {
            _events.send(Event.Message(if (hidden) R.string.post_detail_hidden_done else R.string.post_detail_shown_done))
        },
    ) { forumRepo.setHidden(postId, hidden) }

    /** An admin may moderate even another user's content (the ban check then does not apply). */
    private fun isAdmin(): Boolean = authRepo.currentSession.value?.role?.let(RolePolicy::canAccessAdmin) == true

    private fun run(
        requiresWrite: Boolean,
        onSuccess: suspend () -> Unit = {},
        block: suspend () -> Result<Unit>,
    ) {
        if (_busy.value) return
        if (requiresWrite && !authRepo.canWrite()) {
            _events.trySend(Event.Message(R.string.error_banned))
            return
        }
        viewModelScope.launch {
            _busy.value = true
            try {
                when (val r = block()) {
                    is Result.Success -> onSuccess()
                    is Result.Failure -> _events.send(Event.Message(r.messageRes))
                }
            } finally {
                _busy.value = false
            }
        }
    }

    class Factory(private val container: AppContainer, private val postId: String) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(PostDetailViewModel::class.java)) {
                "Unknown ViewModel ${modelClass.name}"
            }
            val vm = PostDetailViewModel(
                postId = postId,
                forumRepo = container.forumRepo,
                authRepo = container.authRepo,
                postDao = container.db.postDao(),
                userDao = container.db.userDao(),
            )
            return modelClass.cast(vm)!!
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

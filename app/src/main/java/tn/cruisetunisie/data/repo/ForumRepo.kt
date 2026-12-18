package tn.cruisetunisie.data.repo

import android.net.Uri
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.FORUM_TAGS
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.core.PostError
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.MediaType
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.ReportEntity
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.remote.FirebaseErrors
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.data.remote.mappers.toCommentEntity
import tn.cruisetunisie.data.remote.mappers.toMap
import tn.cruisetunisie.data.remote.mappers.toPostEntity
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Community forum (SPEC §5.6): posts, likes, comments, reports and admin moderation.
 *
 * Reading: Room only (single source of truth). Posts are fed by RemoteListeners (and [refresh]); the
 * comments of a post are listened to only while its detail screen collects [observeComments].
 * Writing: Room first (optimistic UI), then Firestore. A single document write that fails for network
 * reasons goes to the offline queue (PendingOp); multi-document writes (like, comment + counter) use a
 * WriteBatch, which the Firestore offline cache keeps and sends when the network is back.
 * A write refused by firestore.rules is rolled back in Room and returns a French error.
 *
 * Query shapes match firestore.rules (rules are not filters) and need no composite index:
 * admin = whole collection; member = hidden == false, plus my own posts (authorId == me) to see my hidden ones.
 */
class ForumRepo(private val container: AppContainer) {

    private val postDao get() = container.db.postDao()
    private val commentDao get() = container.db.commentDao()
    private val reportDao get() = container.db.reportDao()
    private val userDao get() = container.db.userDao()
    private val online get() = container.firebase.isConfigured
    private val fs get() = container.firestore.db

    // ---------------------------------------------------------------- reading

    /** Every post in Room (hidden ones included): the UI filters/sorts with ForumLogic.apply. */
    fun observeFeed(): Flow<List<PostEntity>> = postDao.observeAll()

    fun observePost(id: String): Flow<PostEntity?> = postDao.observeById(id)

    /**
     * Comments of one post, oldest first. While collected (and Firebase is configured), a snapshot listener on
     * posts/{id}/comments copies them into Room; it is removed when the screen stops collecting.
     */
    fun observeComments(postId: String): Flow<List<CommentEntity>> = channelFlow {
        val writeLock = Mutex()
        val registration = if (online) {
            fs.collection("$POSTS/$postId/$COMMENTS")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener { snap, error ->
                    if (error != null || snap == null) return@addSnapshotListener
                    val remote = snap.documents.mapNotNull { it.toCommentEntity() }
                    val removed = snap.documentChanges
                        .filter { it.type == DocumentChange.Type.REMOVED }
                        .map { it.document.id }
                    val fullSync = !snap.metadata.isFromCache
                    launch(Dispatchers.IO) {
                        writeLock.withLock {
                            removed.forEach { commentDao.delete(it) }
                            for (c in remote) {
                                val local = commentDao.getById(c.id)
                                if (local == null || c.updatedAt >= local.updatedAt) commentDao.upsert(c)
                            }
                            if (fullSync) {
                                // A server snapshot is complete: local comments missing from it were deleted.
                                val ids = remote.map { it.id }.toSet()
                                commentDao.getByPostOnce(postId)
                                    .filter { it.id !in ids }
                                    .forEach { commentDao.delete(it.id) }
                            }
                        }
                    }
                }
        } else {
            null
        }
        launch { commentDao.observeByPost(postId).collect { send(it) } }
        awaitClose { registration?.remove() }
    }

    /**
     * One-shot download of the posts I may read (pull to refresh), last-write-wins into Room, then
     * recomputes likedByMe from posts/{pid}/likes/{myUid}.
     */
    suspend fun refresh(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!online) return@withContext Result.Success(Unit)
        val session = container.authRepo.currentSession.value
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        var lastError: Exception? = null
        var successes = 0
        val fetched = mutableMapOf<String, PostEntity>()
        for (q in readableQueries(session.uid, session.role == Role.ADMIN)) {
            try {
                val snap = withTimeout(REMOTE_TIMEOUT_MS) { q.get().await() }
                snap.documents.mapNotNull { it.toPostEntity() }.forEach { fetched[it.id] = it }
                successes++
            } catch (e: TimeoutCancellationException) {
                lastError = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (successes == 0 && lastError != null) {
            return@withContext Result.Failure(FirebaseErrors.messageFor(lastError), lastError)
        }

        val liked = likedPostIds(session.uid, fetched.values.filter { it.likeCount > 0 }.map { it.id })
        for (remote in fetched.values) {
            val local = postDao.getById(remote.id)
            val likedByMe = liked[remote.id] ?: local?.likedByMe ?: false
            if (local == null || remote.updatedAt >= local.updatedAt) {
                postDao.upsert(remote.copy(likedByMe = likedByMe))
            } else if (local.likedByMe != likedByMe) {
                postDao.setLiked(local.id, likedByMe, local.likeCount)
            }
        }
        Result.Success(Unit)
    }

    /**
     * Query shapes accepted by firestore.rules for posts (also used by RemoteListeners). No orderBy on the
     * member queries: equality + orderBy on another field would need a composite index; Room sorts instead.
     */
    fun readableQueries(uid: String, isAdmin: Boolean): List<Query> {
        val posts = fs.collection(POSTS)
        return if (isAdmin) {
            listOf(posts.orderBy("createdAt", Query.Direction.DESCENDING).limit(POSTS_LIMIT))
        } else {
            listOf(
                posts.whereEqualTo("hidden", false).orderBy("createdAt", Query.Direction.DESCENDING).limit(POSTS_LIMIT),
                posts.whereEqualTo("authorId", uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(POSTS_LIMIT),
            )
        }
    }

    /**
     * For each post id, whether posts/{id}/likes/{uid} exists (null when the read failed: keep the local
     * value). Reads run in parallel, each with its own timeout.
     */
    suspend fun likedPostIds(uid: String, postIds: List<String>): Map<String, Boolean?> = coroutineScope {
        if (!online || postIds.isEmpty()) return@coroutineScope emptyMap()
        postIds.map { id ->
            async {
                val exists: Boolean? = try {
                    withTimeoutOrNull(REMOTE_TIMEOUT_MS) {
                        fs.document("$POSTS/$id/$LIKES/$uid").get().await().exists()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                id to exists
            }
        }.awaitAll().toMap()
    }

    // ---------------------------------------------------------------- writing

    /**
     * Uploads the optional photo/video (determinate progress through [onProgress]), then creates the post.
     * Tags = [tags] + the #tags written in the text, limited to the forum tags. Returns the new post id.
     */
    suspend fun createPost(
        text: String,
        tags: List<String>,
        media: Uri?,
        mediaType: MediaType?,
        onProgress: (Int) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        checkCanWrite()?.let { return@withContext it }
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val clean = text.trim()
        postErrorRes(ForumLogic.validatePost(clean, media != null))?.let { return@withContext Result.Failure(it) }

        val type = if (media != null) mediaType ?: MediaType.IMAGE else null
        val mediaUrl = if (media != null) {
            val kind = if (type == MediaType.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE
            when (val up = container.mediaStorage.upload(media, kind, onProgress)) {
                is Result.Success -> up.data
                is Result.Failure -> return@withContext up
            }
        } else {
            null
        }

        val allTags = (tags.mapNotNull { ForumLogic.normalizeTag(it) } + ForumLogic.extractTags(clean))
            .distinct()
            .sortedBy { FORUM_TAGS.indexOf(it) }
        val id = if (online) fs.collection(POSTS).document().id else UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val post = PostEntity(
            id = id,
            authorId = uid,
            authorName = myName(uid),
            text = clean,
            mediaUrl = mediaUrl,
            mediaType = type,
            tags = allTags,
            createdAt = now,
            updatedAt = now,
        )
        postDao.upsert(post)
        if (!online) return@withContext Result.Success(id)

        when (val r = writeSingle(OpType.CREATE, POSTS, id, post.toMap()) { postDao.delete(id) }) {
            is Result.Success -> Result.Success(id)
            is Result.Failure -> r
        }
    }

    /** Like / unlike: likes/{myUid} document + likeCount ±1 in one batch; Room is updated first. */
    suspend fun toggleLike(postId: String): Result<Unit> = withContext(Dispatchers.IO) {
        checkCanWrite()?.let { return@withContext it }
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val post = postDao.getById(postId) ?: return@withContext Result.Failure(R.string.forum_error_post_not_found)
        val liked = !post.likedByMe
        val step = if (liked) 1L else -1L
        if (!liked && post.likeCount <= 0) {
            // Counter already at 0 (stale cache): only fix the local flag, the rules refuse a negative count.
            postDao.setLiked(postId, false, 0)
            return@withContext Result.Success(Unit)
        }
        postDao.setLiked(postId, liked, (post.likeCount + step.toInt()).coerceAtLeast(0))
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        val likeRef = fs.document("$POSTS/$postId/$LIKES/$uid")
        if (liked) batch.set(likeRef, mapOf("uid" to uid, "createdAt" to System.currentTimeMillis()))
        else batch.delete(likeRef)
        batch.update(
            fs.document("$POSTS/$postId"),
            mapOf("likeCount" to FieldValue.increment(step), "updatedAt" to System.currentTimeMillis()),
        )
        commit(batch) { postDao.setLiked(postId, post.likedByMe, post.likeCount) }
    }

    /** Adds a comment and increments commentCount (one batch). */
    suspend fun addComment(postId: String, text: String): Result<Unit> = withContext(Dispatchers.IO) {
        checkCanWrite()?.let { return@withContext it }
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val clean = text.trim()
        commentErrorRes(ForumLogic.validateComment(clean))?.let { return@withContext Result.Failure(it) }
        val post = postDao.getById(postId) ?: return@withContext Result.Failure(R.string.forum_error_post_not_found)

        val collection = "$POSTS/$postId/$COMMENTS"
        val id = if (online) fs.collection(collection).document().id else UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val comment = CommentEntity(
            id = id,
            postId = postId,
            authorId = uid,
            authorName = myName(uid),
            text = clean,
            createdAt = now,
            updatedAt = now,
        )
        commentDao.upsert(comment)
        postDao.upsert(post.copy(commentCount = post.commentCount + 1))
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        batch.set(fs.document("$collection/$id"), comment.toMap())
        batch.update(
            fs.document("$POSTS/$postId"),
            mapOf("commentCount" to FieldValue.increment(1L), "updatedAt" to now),
        )
        commit(batch) {
            commentDao.delete(id)
            postDao.getById(postId)?.let { postDao.upsert(it.copy(commentCount = (it.commentCount - 1).coerceAtLeast(0))) }
        }
    }

    /** Deletes a comment (its author or the admin) and decrements commentCount (one batch). */
    suspend fun deleteComment(postId: String, commentId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = container.authRepo.currentSession.value
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val comment = commentDao.getById(commentId)
            ?: return@withContext Result.Failure(R.string.forum_error_comment_not_found)
        if (!RolePolicy.canModerateContent(session.role, comment.authorId == session.uid, session.banned)) {
            return@withContext Result.Failure(if (session.banned) R.string.error_banned else R.string.error_permission_denied)
        }
        val post = postDao.getById(postId)
        commentDao.delete(commentId)
        if (post != null) postDao.upsert(post.copy(commentCount = (post.commentCount - 1).coerceAtLeast(0)))
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        batch.delete(fs.document("$POSTS/$postId/$COMMENTS/$commentId"))
        if (post != null && post.commentCount > 0) {
            batch.update(
                fs.document("$POSTS/$postId"),
                mapOf("commentCount" to FieldValue.increment(-1L), "updatedAt" to System.currentTimeMillis()),
            )
        }
        commit(batch) {
            commentDao.upsert(comment)
            if (post != null) postDao.upsert(post)
        }
    }

    /**
     * Deletes a post (its author or the admin). Its comments are only removed from Room: in Firestore a post
     * author may not delete other people's comments, so the subcollection stays orphaned (never listed).
     */
    suspend fun deletePost(postId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = container.authRepo.currentSession.value
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val post = postDao.getById(postId) ?: return@withContext Result.Failure(R.string.forum_error_post_not_found)
        if (!RolePolicy.canModerateContent(session.role, post.authorId == session.uid, session.banned)) {
            return@withContext Result.Failure(if (session.banned) R.string.error_banned else R.string.error_permission_denied)
        }
        postDao.delete(postId)
        commentDao.deleteByPost(postId)
        if (!online) return@withContext Result.Success(Unit)
        writeSingle(OpType.DELETE, POSTS, postId, emptyMap()) { postDao.upsert(post) }
    }

    /** Admin only: pins a post at the top of the feed (or unpins it). */
    suspend fun setPinned(postId: String, pinned: Boolean): Result<Unit> =
        adminUpdate(postId, "pinned", pinned) { it.copy(pinned = pinned) }

    /** Admin only: hides a post from the members (it stays visible to the admin and its author). */
    suspend fun setHidden(postId: String, hidden: Boolean): Result<Unit> =
        adminUpdate(postId, "hidden", hidden) { it.copy(hidden = hidden) }

    /**
     * Sends a report to the moderation queue. [targetType]: "post", "comment", "user" or "event" (stored in
     * upper case, like ReportEntity documents it). The reason is the label chosen in the report sheet.
     */
    suspend fun report(targetType: String, targetId: String, reason: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            checkCanWrite()?.let { return@withContext it }
            val session = container.authRepo.currentSession.value
                ?: return@withContext Result.Failure(R.string.error_permission_denied)
            val cleanReason = reason.trim()
            if (cleanReason.isEmpty()) return@withContext Result.Failure(R.string.forum_error_report_reason)
            if (cleanReason.length > REPORT_REASON_MAX) {
                return@withContext Result.Failure(R.string.forum_error_report_too_long)
            }
            val id = if (online) fs.collection(REPORTS).document().id else UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val report = ReportEntity(
                id = id,
                targetType = targetType.trim().uppercase(),
                targetId = targetId,
                reporterId = session.uid,
                reason = cleanReason,
                status = STATUS_OPEN,
                createdAt = now,
                updatedAt = now,
            )
            // Only the admin can read reports: a member's report is not kept in Room.
            val isAdmin = RolePolicy.canAccessAdmin(session.role)
            if (isAdmin) reportDao.upsert(report)
            if (!online) return@withContext Result.Success(Unit)
            writeSingle(OpType.CREATE, REPORTS, id, report.toMap()) { if (isAdmin) reportDao.delete(id) }
        }

    // ---------------------------------------------------------------- internals

    private suspend fun adminUpdate(
        postId: String,
        field: String,
        value: Boolean,
        change: (PostEntity) -> PostEntity,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = container.authRepo.currentSession.value
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        if (!RolePolicy.canAccessAdmin(session.role)) {
            return@withContext Result.Failure(R.string.forum_error_admin_only)
        }
        val post = postDao.getById(postId) ?: return@withContext Result.Failure(R.string.forum_error_post_not_found)
        val now = System.currentTimeMillis()
        postDao.upsert(change(post).copy(updatedAt = now))
        if (!online) return@withContext Result.Success(Unit)
        writeSingle(OpType.UPDATE, POSTS, postId, mapOf(field to value, "updatedAt" to now)) { postDao.upsert(post) }
    }

    /**
     * Writes one document: direct Firestore call with a timeout; network trouble -> offline queue (success
     * for the UI); refused by the rules -> [rollback] and a French error.
     */
    private suspend fun writeSingle(
        op: OpType,
        collection: String,
        id: String,
        data: Map<String, Any?>,
        rollback: suspend () -> Unit,
    ): Result<Unit> {
        val path = "$collection/$id"
        return try {
            withTimeout(REMOTE_TIMEOUT_MS) {
                when (op) {
                    OpType.CREATE -> container.firestore.set(path, data, merge = false)
                    OpType.UPDATE -> container.firestore.update(path, data)
                    OpType.DELETE -> container.firestore.delete(path)
                }
            }
            Result.Success(Unit)
        } catch (_: TimeoutCancellationException) {
            container.enqueueOp(op, collection, id, data)
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                container.enqueueOp(op, collection, id, data)
                Result.Success(Unit)
            } else {
                rollback()
                Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } catch (_: Exception) {
            container.enqueueOp(op, collection, id, data)
            Result.Success(Unit)
        }
    }

    /** Commits a batch; offline it stays in the Firestore cache (success); refused -> [rollback]. */
    private suspend fun commit(batch: WriteBatch, rollback: suspend () -> Unit): Result<Unit> =
        try {
            withTimeout(REMOTE_TIMEOUT_MS) { batch.commit().await() }
            Result.Success(Unit)
        } catch (_: TimeoutCancellationException) {
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                Result.Success(Unit)
            } else {
                rollback()
                Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } catch (e: Exception) {
            rollback()
            Result.Failure(FirebaseErrors.messageFor(e), e)
        }

    private fun checkCanWrite(): Result.Failure? = when {
        container.authRepo.currentSession.value == null -> Result.Failure(R.string.error_permission_denied)
        !container.authRepo.canWrite() -> Result.Failure(R.string.error_banned)
        else -> null
    }

    private fun myUid(): String? = container.authRepo.currentSession.value?.uid

    private suspend fun myName(uid: String): String = userDao.getById(uid)?.displayName.orEmpty()

    private fun postErrorRes(error: PostError?): Int? = when (error) {
        null -> null
        PostError.EMPTY -> R.string.forum_error_post_empty
        PostError.TOO_LONG -> R.string.forum_error_post_too_long
    }

    private fun commentErrorRes(error: PostError?): Int? = when (error) {
        null -> null
        PostError.EMPTY -> R.string.forum_error_comment_empty
        PostError.TOO_LONG -> R.string.forum_error_comment_too_long
    }

    companion object {
        const val POSTS = "posts"
        const val COMMENTS = "comments"
        const val LIKES = "likes"
        const val REPORTS = "reports"
        const val STATUS_OPEN = "OPEN"
        const val POSTS_LIMIT = 100L
        const val REPORT_REASON_MAX = 500
        private const val REMOTE_TIMEOUT_MS = 5_000L
    }
}

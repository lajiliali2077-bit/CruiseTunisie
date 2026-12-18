package tn.cruisetunisie.data.repo

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.AdminLogic
import tn.cruisetunisie.core.ReportTarget
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.ReportEntity
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.FirebaseErrors
import tn.cruisetunisie.data.remote.mappers.toReportEntity
import tn.cruisetunisie.data.remote.mappers.toUserEntity
import kotlin.coroutines.cancellation.CancellationException

/** The 4 figures of the admin dashboard readout. */
data class AdminCounters(val users: Int, val upcomingEvents: Int, val posts: Int, val openReports: Int)

/** Where « Ouvrir » leads for a report (null target = nothing to open). */
sealed interface AdminTarget {
    data class Post(val postId: String) : AdminTarget
    data class Event(val eventId: String) : AdminTarget
    data class User(val uid: String) : AdminTarget
}

/**
 * Administration (SPEC §5.7): members (ban / un-ban), moderation reports and dashboard counters.
 *
 * Reading: Room only (single source of truth); [refreshAll] downloads users and reports (admin-only collection) and
 * merges them last-write-wins. Writing: Room first (optimistic UI), then a single Firestore update; refused by
 * firestore.rules -> Room is rolled back and a French error is returned. Every entry point checks
 * RolePolicy.canAccessAdmin: the UI hides the screen, the rules refuse the writes, and this class refuses too.
 */
class AdminRepo(private val container: AppContainer) {

    private val userDao get() = container.db.userDao()
    private val reportDao get() = container.db.reportDao()
    private val postDao get() = container.db.postDao()
    private val eventDao get() = container.db.eventDao()
    private val commentDao get() = container.db.commentDao()
    private val online get() = container.firebase.isConfigured
    private val fs get() = container.firestore.db

    // ---------------------------------------------------------------- reading

    fun observeUsers(): Flow<List<UserEntity>> = userDao.observeAll()

    fun observeReports(): Flow<List<ReportEntity>> = reportDao.observeAll()

    /** Live counters computed from Room; "upcoming" is re-evaluated every minute as time passes. */
    fun observeCounters(): Flow<AdminCounters> = combine(
        userDao.observeAll(),
        eventDao.observeAll(),
        postDao.observeAll(),
        reportDao.observeAll(),
        minuteTicker(),
    ) { users, events, posts, reports, now ->
        AdminCounters(
            users = users.size,
            upcomingEvents = AdminLogic.countUpcoming(events, now),
            posts = posts.size,
            openReports = AdminLogic.openReports(reports).size,
        )
    }.distinctUntilChanged()

    /**
     * Pull to refresh: users (limit 500) and reports into Room (last-write-wins on updatedAt), then posts and events
     * through their own repositories (best effort) so the « Contenus » tab is current.
     */
    suspend fun refreshAll(): Result<Unit> = withContext(Dispatchers.IO) {
        checkAdmin()?.let { return@withContext it }
        if (!online) return@withContext Result.Success(Unit)
        val result = try {
            withTimeout(REMOTE_TIMEOUT_MS) {
                val users = fs.collection(USERS).limit(USERS_LIMIT).get().await()
                users.documents.mapNotNull { it.toUserEntity() }.forEach { remote ->
                    val local = userDao.getById(remote.uid)
                    if (local == null || remote.updatedAt >= local.updatedAt) userDao.upsert(remote)
                }
                val reports = fs.collection(REPORTS).get().await()
                reports.documents.mapNotNull { it.toReportEntity() }.forEach { remote ->
                    val local = reportDao.getById(remote.id)
                    if (local == null || remote.updatedAt >= local.updatedAt) reportDao.upsert(remote)
                }
            }
            Result.Success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.Failure(R.string.error_network, e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.Failure(FirebaseErrors.messageFor(e), e)
        }
        container.forumRepo.refresh()
        container.eventRepo.refresh()
        result
    }

    // ---------------------------------------------------------------- members

    /** Bans or re-activates a member (rules: admin may change only banned + updatedAt; never an admin or myself). */
    suspend fun setBanned(uid: String, banned: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        checkAdmin()?.let { return@withContext it }
        val session = container.authRepo.currentSession.value
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val user = userDao.getById(uid) ?: return@withContext Result.Failure(R.string.error_not_found)
        if (!AdminLogic.canBan(session.role, user, session.uid)) {
            return@withContext Result.Failure(R.string.admin_error_cannot_ban)
        }
        if (user.banned == banned) return@withContext Result.Success(Unit)
        val now = System.currentTimeMillis()
        update(
            path = "$USERS/$uid",
            fields = mapOf("banned" to banned, "updatedAt" to now),
            apply = { userDao.upsert(user.copy(banned = banned, updatedAt = now)) },
            rollback = { userDao.upsert(user) },
        )
    }

    // ---------------------------------------------------------------- reports

    /** Closes a report with [status] = RESOLVED (content handled) or DISMISSED (rejected). */
    suspend fun resolveReport(id: String, status: String): Result<Unit> = withContext(Dispatchers.IO) {
        checkAdmin()?.let { return@withContext it }
        if (status != AdminLogic.STATUS_RESOLVED && status != AdminLogic.STATUS_DISMISSED) {
            return@withContext Result.Failure(R.string.error_generic)
        }
        val report = reportDao.getById(id) ?: return@withContext Result.Failure(R.string.error_not_found)
        val now = System.currentTimeMillis()
        update(
            path = "$REPORTS/$id",
            fields = mapOf("status" to status, "updatedAt" to now),
            apply = { reportDao.upsert(report.copy(status = status, updatedAt = now)) },
            rollback = { reportDao.upsert(report) },
        )
    }

    /** Destination of « Ouvrir »: the post (also for a comment whose post is known), the event or the profile. */
    suspend fun targetOf(report: ReportEntity): AdminTarget? = withContext(Dispatchers.IO) {
        when (AdminLogic.targetOf(report.targetType)) {
            ReportTarget.POST -> postDao.getById(report.targetId)?.let { AdminTarget.Post(it.id) }
            ReportTarget.COMMENT -> commentDao.getById(report.targetId)?.let { AdminTarget.Post(it.postId) }
            ReportTarget.EVENT -> eventDao.getById(report.targetId)?.let { AdminTarget.Event(it.id) }
            ReportTarget.USER -> AdminTarget.User(report.targetId)
            ReportTarget.UNKNOWN -> null
        }
    }

    /**
     * « Masquer le contenu »: hides the reported post or event, deletes the reported comment when its post is known
     * locally, then resolves the report. A target that no longer exists simply resolves the report.
     */
    suspend fun hideReportedContent(report: ReportEntity): Result<Unit> = withContext(Dispatchers.IO) {
        checkAdmin()?.let { return@withContext it }
        val action: Result<Unit> = when (AdminLogic.targetOf(report.targetType)) {
            ReportTarget.POST ->
                if (postDao.getById(report.targetId) != null) container.forumRepo.setHidden(report.targetId, true)
                else Result.Success(Unit)
            ReportTarget.EVENT ->
                if (eventDao.getById(report.targetId) != null) container.eventRepo.setHidden(report.targetId, true)
                else Result.Success(Unit)
            ReportTarget.COMMENT -> {
                val comment = commentDao.getById(report.targetId)
                if (comment != null) container.forumRepo.deleteComment(comment.postId, comment.id)
                else Result.Success(Unit)
            }
            ReportTarget.USER, ReportTarget.UNKNOWN -> Result.Success(Unit)
        }
        if (action is Result.Failure) return@withContext action
        resolveReport(report.id, AdminLogic.STATUS_RESOLVED)
    }

    // ---------------------------------------------------------------- internals

    private fun checkAdmin(): Result.Failure? {
        val role = container.authRepo.currentSession.value?.role
        return if (role != null && RolePolicy.canAccessAdmin(role)) null else Result.Failure(R.string.admin_error_admin_only)
    }

    /**
     * Optimistic single-document update: [apply] in Room, then Firestore. Timeout / no network: the Firestore SDK keeps
     * the write queued and Room is kept. Refused (rules, missing document): [rollback] and a French error.
     */
    private suspend fun update(
        path: String,
        fields: Map<String, Any?>,
        apply: suspend () -> Unit,
        rollback: suspend () -> Unit,
    ): Result<Unit> {
        apply()
        if (!online) return Result.Success(Unit)
        return try {
            withTimeout(REMOTE_TIMEOUT_MS) { fs.document(path).update(fields).await() }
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
    }

    private fun minuteTicker(): Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(TICK_MS)
        }
    }

    companion object {
        const val USERS = "users"
        const val REPORTS = "reports"
        const val USERS_LIMIT = 500L
        private const val REMOTE_TIMEOUT_MS = 8_000L
        private const val TICK_MS = 60_000L
    }
}

package tn.cruisetunisie.data.repo

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.remote.FirebaseErrors
import tn.cruisetunisie.data.remote.mappers.toEventEntity
import tn.cruisetunisie.data.remote.mappers.toMap
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Events: Sorties and Car meets (SPEC §5.3). Reads come from Room only (fed by RemoteListeners and [refresh]).
 * Writes: Room first (optimistic, the screen updates at once), then Firestore with a short timeout.
 * Offline (timeout / UNAVAILABLE) the write stays queued (Firestore cache, or the pending_ops outbox for a
 * creation); refused by the rules, Room is rolled back and a French error is returned.
 * Local mode (no google-services.json): Room only.
 *
 * Firestore rules are not filters: [refresh] only runs queries whose every result is readable
 * (PUBLIC, my groups, organizer, participant), or the whole collection for the admin.
 */
class EventRepo(private val container: AppContainer) {

    private val eventDao get() = container.db.eventDao()
    private val groupDao get() = container.db.groupDao()
    private val online get() = container.firebase.isConfigured
    private val fs get() = container.firestore.db

    // ---------------------------------------------------------------- reads

    /** Every event in Room, soonest first; filtering / sorting is done by EventFilter. */
    fun observeVisibleEvents(): Flow<List<EventEntity>> = eventDao.observeAll()

    fun observeEvent(id: String): Flow<EventEntity?> = eventDao.observeById(id)

    /** One-shot download of the events I may read, into Room (last-write-wins on updatedAt). */
    suspend fun refresh(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!online) return@withContext Result.Success(Unit)
        val session = container.authRepo.currentSession.value
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val queries = readableQueries(session.uid, session.role == Role.ADMIN)
        var lastError: Exception? = null
        var successes = 0
        for (q in queries) {
            try {
                val snap = withTimeout(REMOTE_TIMEOUT_MS) { q.get().await() }
                snap.documents.mapNotNull { it.toEventEntity() }.forEach { upsertIfNewer(it) }
                successes++
            } catch (e: TimeoutCancellationException) {
                lastError = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One refused query (e.g. my groups) must not hide the others.
                lastError = e
            }
        }
        if (successes > 0 || lastError == null) Result.Success(Unit)
        else Result.Failure(FirebaseErrors.messageFor(lastError), lastError)
    }

    /**
     * The 4 query shapes accepted by firestore.rules (canReadEvent), or the whole collection for the admin.
     * Group ids go by chunks of 10 (safe limit of array-contains-any). Also used by RemoteListeners.
     */
    suspend fun readableQueries(uid: String, isAdmin: Boolean): List<Query> {
        val events = fs.collection(EVENTS)
        if (isAdmin) return listOf(upcoming(events))
        val myGroupIds = myGroupIds(uid)
        return buildList {
            add(upcoming(events.whereEqualTo("visibility", "PUBLIC")))
            myGroupIds.chunked(ARRAY_ANY_CHUNK).forEach { add(upcoming(events.whereArrayContainsAny("groupIds", it))) }
            add(upcoming(events.whereEqualTo("organizerId", uid)))
            add(upcoming(events.whereArrayContains("participantIds", uid)))
        }
    }

    /** Ids of my groups, from Room (same list as users/{uid}.groupIds, kept in step by GroupRepo). */
    suspend fun myGroupIds(uid: String): List<String> =
        groupDao.getAll().filter { uid in it.memberIds }.map { it.id }.sorted()

    // ---------------------------------------------------------------- writes

    /** A new document id (Firestore id when online, so the event keeps it after sync). */
    fun newId(): String = if (online) fs.collection(EVENTS).document().id else UUID.randomUUID().toString()

    /** Saves a new event (already validated by EventValidator) and returns its id. */
    suspend fun create(entity: EventEntity): Result<String> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        if (entity.organizerId != uid) return@withContext Result.Failure(R.string.error_permission_denied)
        eventDao.upsert(entity)
        if (!online) return@withContext Result.Success(entity.id)

        val data = entity.toMap()
        try {
            withTimeout(REMOTE_TIMEOUT_MS) { fs.document("$EVENTS/${entity.id}").set(data).await() }
            Result.Success(entity.id)
        } catch (_: TimeoutCancellationException) {
            container.enqueueOp(OpType.CREATE, EVENTS, entity.id, data)
            Result.Success(entity.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                container.enqueueOp(OpType.CREATE, EVENTS, entity.id, data)
                Result.Success(entity.id)
            } else {
                eventDao.delete(entity.id)
                Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } catch (e: Exception) {
            eventDao.delete(entity.id)
            Result.Failure(FirebaseErrors.messageFor(e), e)
        }
    }

    /** Joins the event (adds only my uid to participantIds, as the rules require), within capacity. */
    suspend fun join(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val event = eventDao.getById(id) ?: return@withContext Result.Failure(R.string.event_error_not_found)
        if (uid in event.participantIds) return@withContext Result.Success(Unit)
        if (event.status == EventStatus.CANCELLED || event.status == EventStatus.DONE) {
            return@withContext Result.Failure(R.string.event_error_closed)
        }
        if (event.participantIds.size >= event.capacity) return@withContext Result.Failure(R.string.event_error_full)

        val now = System.currentTimeMillis()
        val updated = event.copy(participantIds = event.participantIds + uid, updatedAt = now)
        writeRemote(
            before = event,
            after = updated,
            fields = mapOf("participantIds" to FieldValue.arrayUnion(uid), "updatedAt" to now),
        )
    }

    /** Leaves the event. The organizer cannot leave their own event (they cancel it instead). */
    suspend fun leave(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val event = eventDao.getById(id) ?: return@withContext Result.Failure(R.string.event_error_not_found)
        if (uid !in event.participantIds) return@withContext Result.Success(Unit)
        if (event.organizerId == uid) return@withContext Result.Failure(R.string.event_error_organizer_leave)

        val now = System.currentTimeMillis()
        val updated = event.copy(participantIds = event.participantIds - uid, updatedAt = now)
        writeRemote(
            before = event,
            after = updated,
            fields = mapOf("participantIds" to FieldValue.arrayRemove(uid), "updatedAt" to now),
        )
    }

    /** Cancels the event (organizer, or admin for any event). */
    suspend fun cancel(id: String): Result<Unit> = setStatus(id, EventStatus.CANCELLED)

    /** Hides / shows the event (moderation: admin, or the organizer). */
    suspend fun setHidden(id: String, hidden: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val event = when (val r = editableEvent(id)) {
            is Result.Failure -> return@withContext r
            is Result.Success -> r.data
        }
        if (event.hidden == hidden) return@withContext Result.Success(Unit)
        val now = System.currentTimeMillis()
        writeRemote(
            before = event,
            after = event.copy(hidden = hidden, updatedAt = now),
            fields = mapOf("hidden" to hidden, "updatedAt" to now),
        )
    }

    /** Changes the status (organizer or admin): ONGOING / DONE in phase 6, CANCELLED here. */
    suspend fun setStatus(id: String, status: EventStatus): Result<Unit> = withContext(Dispatchers.IO) {
        val event = when (val r = editableEvent(id)) {
            is Result.Failure -> return@withContext r
            is Result.Success -> r.data
        }
        if (event.status == status) return@withContext Result.Success(Unit)
        val now = System.currentTimeMillis()
        writeRemote(
            before = event,
            after = event.copy(status = status, updatedAt = now),
            fields = mapOf("status" to status.name, "updatedAt" to now),
        )
    }

    // ---------------------------------------------------------------- helpers

    /** The event, if I may edit it (RolePolicy.canEditEvent: admin, or organizer not banned). */
    private suspend fun editableEvent(id: String): Result<EventEntity> {
        val session = container.authRepo.currentSession.value ?: return Result.Failure(R.string.error_permission_denied)
        val event = eventDao.getById(id) ?: return Result.Failure(R.string.event_error_not_found)
        val allowed = RolePolicy.canEditEvent(session.role, event.organizerId == session.uid, session.banned)
        if (!allowed) return Result.Failure(if (session.banned) R.string.error_banned else R.string.error_permission_denied)
        return Result.Success(event)
    }

    /**
     * Optimistic write: [after] goes to Room, then [fields] are sent with update(). Timeout / no network:
     * Firestore keeps the write queued, Room is kept. Refused: Room goes back to [before].
     */
    private suspend fun writeRemote(before: EventEntity, after: EventEntity, fields: Map<String, Any?>): Result<Unit> {
        eventDao.upsert(after)
        if (!online) return Result.Success(Unit)
        return try {
            withTimeout(REMOTE_TIMEOUT_MS) { fs.document("$EVENTS/${before.id}").update(fields).await() }
            Result.Success(Unit)
        } catch (_: TimeoutCancellationException) {
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                Result.Success(Unit)
            } else {
                eventDao.upsert(before)
                Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } catch (e: Exception) {
            eventDao.upsert(before)
            Result.Failure(FirebaseErrors.messageFor(e), e)
        }
    }

    private suspend fun upsertIfNewer(remote: EventEntity) {
        val local = eventDao.getById(remote.id)
        if (local == null || remote.updatedAt >= local.updatedAt) eventDao.upsert(remote)
    }

    private fun myUid(): String? = container.authRepo.currentSession.value?.uid

    companion object {
        const val EVENTS = "events"
        const val ARRAY_ANY_CHUNK = 10

        /** SPEC 5.8: only upcoming events are synced (started less than 6 h ago), at most 200 per query. */
        const val UPCOMING_GRACE_MS = 6 * 60 * 60 * 1000L
        const val UPCOMING_LIMIT = 200L

        /** Restricts an event query to upcoming events, ordered by start (composite indexes in firestore.indexes.json). */
        fun upcoming(q: Query, nowMs: Long = System.currentTimeMillis()): Query =
            q.whereGreaterThanOrEqualTo("startAt", nowMs - UPCOMING_GRACE_MS)
                .orderBy("startAt")
                .limit(UPCOMING_LIMIT)
        private const val REMOTE_TIMEOUT_MS = 5_000L
    }
}

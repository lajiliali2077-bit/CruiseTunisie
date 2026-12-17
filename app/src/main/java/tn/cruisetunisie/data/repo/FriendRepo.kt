package tn.cruisetunisie.data.repo

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.FriendItem
import tn.cruisetunisie.core.FriendSorting
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.FriendshipEntity
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.FirebaseErrors
import tn.cruisetunisie.data.remote.mappers.toMap
import tn.cruisetunisie.data.remote.mappers.toUserEntity
import kotlin.coroutines.cancellation.CancellationException

/** A pending friend request seen from me (incoming: they asked; outgoing: I asked). */
data class FriendRequestItem(
    val friendshipId: String,
    val uid: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String?,
    val updatedAt: Long,
)

/** Link between me and a search result. */
enum class Relation { NONE, FRIEND, REQUEST_SENT, REQUEST_RECEIVED }

data class UserSearchItem(
    val uid: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val relation: Relation,
)

/**
 * Friends (SPEC §5.5). Reads: Room only (fed by RemoteListeners). Writes: Room first, then a direct
 * Firestore write when online so the other user sees it at once; if the network does not answer, the
 * write goes to the offline queue (PendingOp). If Firestore refuses (rules), Room is rolled back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendRepo(private val container: AppContainer) {

    private val friendshipDao get() = container.db.friendshipDao()
    private val userDao get() = container.db.userDao()
    private val locationDao get() = container.db.friendLocationDao()

    // ---------------------------------------------------------------- reads

    fun observeFriends(myUid: String): Flow<List<FriendItem>> =
        friendshipDao.observeForUser(myUid)
            .map { list -> list.filter { it.status == FriendStatus.ACCEPTED }.map { it.otherUid(myUid) }.sorted() }
            .distinctUntilChanged()
            .flatMapLatest { uids ->
                if (uids.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(userDao.observeByIds(uids), locationDao.observeAll()) { users, locations ->
                        val lastSeen = locations.associate { it.uid to it.updatedAt }
                        users.map { user ->
                            FriendItem(
                                uid = user.uid,
                                displayName = user.displayName,
                                username = user.username,
                                avatarUrl = user.avatarUrl,
                                lastActiveAt = lastSeen[user.uid] ?: user.updatedAt.takeIf { it > 0 },
                            )
                        }
                    }
                }
            }

    fun observeIncomingRequests(myUid: String): Flow<List<FriendRequestItem>> = observeRequests(myUid, incoming = true)

    fun observeOutgoingRequests(myUid: String): Flow<List<FriendRequestItem>> = observeRequests(myUid, incoming = false)

    private fun observeRequests(myUid: String, incoming: Boolean): Flow<List<FriendRequestItem>> =
        friendshipDao.observeForUser(myUid)
            .map { list ->
                list.filter {
                    it.status == FriendStatus.PENDING && ((it.requesterId == myUid) != incoming)
                }
            }
            .distinctUntilChanged()
            .flatMapLatest { pending ->
                if (pending.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    userDao.observeByIds(pending.map { it.otherUid(myUid) }).map { users ->
                        val byUid = users.associateBy { it.uid }
                        pending.mapNotNull { f ->
                            val other = byUid[f.otherUid(myUid)] ?: return@mapNotNull null
                            FriendRequestItem(
                                friendshipId = f.id,
                                uid = other.uid,
                                displayName = other.displayName,
                                username = other.username,
                                avatarUrl = other.avatarUrl,
                                updatedAt = f.updatedAt,
                            )
                        }.sortedByDescending { it.updatedAt }
                    }
                }
            }

    /** Friendship (any status) between me and [otherUid], for the read-only profile screen. */
    fun observeFriendship(myUid: String, otherUid: String): Flow<FriendshipEntity?> =
        friendshipDao.observeById(FriendshipEntity.idFor(myUid, otherUid))

    // ---------------------------------------------------------------- search

    /**
     * Username prefix search. Online: Firestore orderBy("username").startAt(q).endAt(q + ""), 20 results,
     * cached in Room. Offline or local mode: search in Room. I am never in the results.
     */
    suspend fun searchUsers(query: String, myUid: String): Result<List<UserSearchItem>> = withContext(Dispatchers.IO) {
        val q = query.trim().removePrefix("@").lowercase()
        if (q.isEmpty()) return@withContext Result.Success(emptyList())

        val users: List<UserEntity> = if (container.firebase.isConfigured) {
            try {
                val snapshot = withTimeout(REMOTE_TIMEOUT_MS) {
                    container.firestore.db.collection("users")
                        .orderBy("username")
                        .startAt(q)
                        .endAt(q + "")
                        .limit(SEARCH_LIMIT)
                        .get()
                        .await()
                }
                val remote = snapshot.documents.mapNotNull { it.toUserEntity() }
                remote.forEach { upsertUserIfNewer(it) }
                remote
            } catch (_: TimeoutCancellationException) {
                searchLocal(q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) searchLocal(q)
                else return@withContext Result.Failure(FirebaseErrors.messageFor(e), e)
            } catch (_: Exception) {
                searchLocal(q)
            }
        } else {
            searchLocal(q)
        }

        val relations = friendshipDao.observeForUser(myUid).first().associateBy { it.otherUid(myUid) }
        val items = users
            .filter { it.uid != myUid }
            .distinctBy { it.uid }
            .map { user ->
                val f = relations[user.uid]
                UserSearchItem(
                    uid = user.uid,
                    username = user.username,
                    displayName = user.displayName,
                    avatarUrl = user.avatarUrl,
                    relation = when {
                        f == null -> Relation.NONE
                        f.status == FriendStatus.ACCEPTED -> Relation.FRIEND
                        f.requesterId == myUid -> Relation.REQUEST_SENT
                        else -> Relation.REQUEST_RECEIVED
                    },
                )
            }
            .sortedBy { it.username }
        Result.Success(items)
    }

    private suspend fun searchLocal(q: String): List<UserEntity> {
        val needle = FriendSorting.normalize(q)
        return userDao.observeAll().first()
            .filter {
                it.username.startsWith(q) || FriendSorting.normalize(it.displayName).contains(needle)
            }
            .take(SEARCH_LIMIT.toInt())
    }

    private suspend fun upsertUserIfNewer(remote: UserEntity) {
        val local = userDao.getById(remote.uid)
        if (local == null || remote.updatedAt >= local.updatedAt) userDao.upsert(remote)
    }

    // ---------------------------------------------------------------- writes

    /** Sends a request; if they already asked me, accepts theirs instead. */
    suspend fun sendRequest(myUid: String, otherUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        if (myUid == otherUid) return@withContext Result.Failure(R.string.error_permission_denied)
        val id = FriendshipEntity.idFor(myUid, otherUid)
        val existing = friendshipDao.getById(id)
        if (existing != null) {
            return@withContext when {
                existing.status == FriendStatus.ACCEPTED -> Result.Success(Unit)
                existing.requesterId == myUid -> Result.Success(Unit)
                else -> acceptRequest(id)
            }
        }
        val users = listOf(myUid, otherUid).sorted()
        val entity = FriendshipEntity(
            id = id,
            userA = users[0],
            userB = users[1],
            requesterId = myUid,
            status = FriendStatus.PENDING,
            updatedAt = System.currentTimeMillis(),
        )
        friendshipDao.upsert(entity)
        writeOrQueue(OpType.CREATE, id, entity.toMap()) { friendshipDao.delete(id) }
    }

    /** Only the user who received the request may accept it (also enforced by firestore.rules). */
    suspend fun acceptRequest(friendshipId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val me = container.authRepo.currentSession.value?.uid
            ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val existing = friendshipDao.getById(friendshipId)
            ?: return@withContext Result.Failure(R.string.error_not_found)
        if (existing.status == FriendStatus.ACCEPTED) return@withContext Result.Success(Unit)
        if (existing.requesterId == me) return@withContext Result.Failure(R.string.error_permission_denied)
        val accepted = existing.copy(status = FriendStatus.ACCEPTED, updatedAt = System.currentTimeMillis())
        friendshipDao.upsert(accepted)
        writeOrQueue(
            OpType.UPDATE,
            friendshipId,
            mapOf("status" to FriendStatus.ACCEPTED.name, "updatedAt" to accepted.updatedAt),
        ) { friendshipDao.upsert(existing) }
    }

    suspend fun declineRequest(friendshipId: String): Result<Unit> = deleteFriendship(friendshipId)

    suspend fun removeFriend(friendshipId: String): Result<Unit> = deleteFriendship(friendshipId)

    /** Decline, cancel my own request, or unfriend: the document is deleted. */
    private suspend fun deleteFriendship(friendshipId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val existing = friendshipDao.getById(friendshipId) ?: return@withContext Result.Success(Unit)
        friendshipDao.delete(friendshipId)
        writeOrQueue(OpType.DELETE, friendshipId, emptyMap()) { friendshipDao.upsert(existing) }
    }

    /**
     * Direct write with a short timeout. Network problem -> offline queue (the change stays in Room and
     * will be pushed by SyncWorker). Refused by the rules -> [rollback] and a French error.
     */
    private suspend fun writeOrQueue(
        op: OpType,
        id: String,
        data: Map<String, Any?>,
        rollback: suspend () -> Unit,
    ): Result<Unit> {
        if (!container.firebase.isConfigured) return Result.Success(Unit) // local mode: Room only
        val path = "$COLLECTION/$id"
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
            container.enqueueOp(op, COLLECTION, id, data)
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                container.enqueueOp(op, COLLECTION, id, data)
                Result.Success(Unit)
            } else {
                rollback()
                Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } catch (_: Exception) {
            container.enqueueOp(op, COLLECTION, id, data)
            Result.Success(Unit)
        }
    }

    private companion object {
        const val COLLECTION = "friendships"
        const val REMOTE_TIMEOUT_MS = 5_000L
        const val SEARCH_LIMIT = 20L
    }
}

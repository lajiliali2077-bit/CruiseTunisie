package tn.cruisetunisie.sync

import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.mappers.toFriendshipEntity
import tn.cruisetunisie.data.remote.mappers.toUserEntity

/**
 * Read side of the sync (SPEC §5.8): Firestore snapshot listeners that copy what the user can see into
 * Room (the UI only reads Room). Started after login / session restore, stopped on logout.
 * Conflicts: last-write-wins on updatedAt (a remote document older than the local row is ignored).
 *
 * Phase 3 listens to: my profile, my friendships, and the profiles of my friends and requesters.
 * Later phases add their listeners in [start] through [register] (groups, events, posts, locations).
 */
class RemoteListeners(private val container: AppContainer) {

    private val registrations = mutableListOf<ListenerRegistration>()

    /** One listener per other user linked to me by a friendship (friend or pending request). */
    private val peopleListeners = mutableMapOf<String, ListenerRegistration>()

    /** Serializes Room writes coming from listener callbacks (they arrive on the main thread). */
    private val roomMutex = Mutex()

    private var currentUid: String? = null

    /** Bumped on stop(): late callbacks from a previous session must not write into Room after logout. */
    @Volatile
    private var generation = 0

    private val db get() = container.firestore.db
    private val userDao get() = container.db.userDao()
    private val friendshipDao get() = container.db.friendshipDao()

    @Synchronized
    fun start(uid: String) {
        if (!container.firebase.isConfigured) return
        if (currentUid == uid && registrations.isNotEmpty()) return
        stop()
        currentUid = uid

        register(db.collection(USERS).document(uid).addSnapshotListener { snap, error ->
            if (error == null && snap != null) onUserDoc(snap)
        })

        register(
            db.collection(FRIENDSHIPS).whereArrayContains("users", uid).addSnapshotListener { snap, error ->
                if (error == null && snap != null) onFriendships(uid, snap)
            },
        )
    }

    @Synchronized
    fun stop() {
        registrations.forEach { it.remove() }
        registrations.clear()
        peopleListeners.values.forEach { it.remove() }
        peopleListeners.clear()
        currentUid = null
        generation++
    }

    private fun register(reg: ListenerRegistration) {
        registrations += reg
    }

    // ---------------------------------------------------------------- handlers

    private fun onUserDoc(snap: DocumentSnapshot) {
        val user = snap.toUserEntity() ?: return
        writeRoom { upsertUserIfNewer(user) }
    }

    private fun onFriendships(myUid: String, snap: QuerySnapshot) {
        val remote = snap.documents.mapNotNull { it.toFriendshipEntity() }
        val removedIds = snap.documentChanges
            .filter { it.type == DocumentChange.Type.REMOVED }
            .map { it.document.id }
        // A server snapshot is complete: local rows missing from it were deleted while we were away.
        val fullSync = !snap.metadata.isFromCache

        writeRoom {
            removedIds.forEach { friendshipDao.delete(it) }
            for (f in remote) {
                val local = friendshipDao.getById(f.id)
                if (local == null || f.updatedAt >= local.updatedAt) friendshipDao.upsert(f)
            }
            if (fullSync) {
                val remoteIds = remote.map { it.id }.toSet()
                friendshipDao.observeForUser(myUid).first()
                    .filter { it.id !in remoteIds }
                    .forEach { friendshipDao.delete(it.id) }
            }
        }
        syncPeopleListeners(remote.map { it.otherUid(myUid) }.toSet())
    }

    /** Attaches a listener to each new friend / requester profile and detaches the ones that left. */
    @Synchronized
    private fun syncPeopleListeners(uids: Set<String>) {
        if (currentUid == null) return
        val gone = peopleListeners.keys - uids
        gone.forEach { peopleListeners.remove(it)?.remove() }
        (uids - peopleListeners.keys).forEach { other ->
            peopleListeners[other] = db.collection(USERS).document(other).addSnapshotListener { snap, error ->
                if (error == null && snap != null) onUserDoc(snap)
            }
        }
    }

    // ---------------------------------------------------------------- Room helpers

    private fun writeRoom(block: suspend () -> Unit) {
        val gen = generation
        container.appScope.launch(Dispatchers.IO) {
            try {
                roomMutex.withLock { if (gen == generation) block() }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                // A bad document must never crash the app; the next snapshot will try again.
            }
        }
    }

    private suspend fun upsertUserIfNewer(remote: UserEntity) {
        val local = userDao.getById(remote.uid)
        if (local == null || remote.updatedAt >= local.updatedAt) userDao.upsert(remote)
    }

    private companion object {
        const val USERS = "users"
        const val FRIENDSHIPS = "friendships"
    }
}

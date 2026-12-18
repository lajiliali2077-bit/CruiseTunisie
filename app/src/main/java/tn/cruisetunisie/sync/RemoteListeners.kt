package tn.cruisetunisie.sync

import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tn.cruisetunisie.data.repo.EventRepo
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.MessageEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.mappers.groupIds
import tn.cruisetunisie.data.remote.mappers.toEventEntity
import tn.cruisetunisie.data.remote.mappers.toFriendLocationEntity
import tn.cruisetunisie.data.remote.mappers.toFriendshipEntity
import tn.cruisetunisie.data.remote.mappers.toGroupEntity
import tn.cruisetunisie.data.remote.mappers.toGroupMemberEntity
import tn.cruisetunisie.data.remote.mappers.toMessageEntity
import tn.cruisetunisie.data.remote.mappers.toPostEntity
import tn.cruisetunisie.data.remote.mappers.toUserEntity

/**
 * Read side of the sync (SPEC §5.8): Firestore snapshot listeners that copy what the user can see into
 * Room (the UI only reads Room). Started after login / session restore, stopped on logout.
 * Conflicts: last-write-wins on updatedAt (a remote document older than the local row is ignored).
 *
 * Listens to: my profile, my friendships and the profiles of my friends and requesters (phase 3);
 * my groups (memberIds array-contains me) and, for each of them, its members and its last 100 messages
 * (phase 4). Per-group listeners are attached when I join and detached when I leave.
 * Events (phase 5): the query shapes accepted by firestore.rules (PUBLIC, my groups by chunks of 10,
 * organizer, participant), or the whole collection for the admin; the "my groups" listeners follow
 * users/{uid}.groupIds (the list the rules check) and are re-attached when it changes.
 * Locations (phase 6): locations where audience array-contains me, LWW upsert, REMOVED = delete.
 * Posts (phase 7): the shapes of ForumRepo.readableQueries (admin: all; member: hidden == false + my own posts),
 * LWW upsert keeping the local likedByMe; the comments of a post are listened to by ForumRepo while it is open.
 */
class RemoteListeners(private val container: AppContainer) {

    /** Members + messages listeners of one group. */
    private class GroupListeners(val members: ListenerRegistration, val messages: ListenerRegistration) {
        fun remove() {
            members.remove()
            messages.remove()
        }
    }

    private val registrations = mutableListOf<ListenerRegistration>()

    /** One listener per other user linked to me by a friendship (friend or pending request). */
    private val peopleListeners = mutableMapOf<String, ListenerRegistration>()

    /** Per-group listeners, keyed by group id. */
    private val groupListeners = mutableMapOf<String, GroupListeners>()

    /** Serializes Room writes coming from listener callbacks (they arrive on the main thread). */
    private val roomMutex = Mutex()

    private var currentUid: String? = null

    /** Event listeners that do not depend on my groups (or the single admin listener). */
    private val eventListeners = mutableListOf<ListenerRegistration>()

    /** "Events of my groups" listeners, one per chunk of 10 group ids. */
    private val eventGroupListeners = mutableListOf<ListenerRegistration>()

    /** Role and group ids the event listeners were built for (null = not attached yet). */
    private var eventsAsAdmin: Boolean? = null
    private var eventGroupIds: List<String>? = null

    /** Forum post listeners and the role they were built for (null = not attached yet). */
    private val postListeners = mutableListOf<ListenerRegistration>()
    private var postsAsAdmin: Boolean? = null

    /** Bumped on stop(): late callbacks from a previous session must not write into Room after logout. */
    @Volatile
    private var generation = 0

    /**
     * Called (main thread) for each chat message that arrives from the server, sent by someone else,
     * after the first server snapshot of that group (old messages never trigger it). Phase 9: notifications.
     */
    @Volatile
    var newMessageListener: ((MessageEntity) -> Unit)? = null

    private val db get() = container.firestore.db
    private val userDao get() = container.db.userDao()
    private val friendshipDao get() = container.db.friendshipDao()
    private val groupDao get() = container.db.groupDao()
    private val messageDao get() = container.db.messageDao()
    private val eventDao get() = container.db.eventDao()
    private val locationDao get() = container.db.friendLocationDao()
    private val postDao get() = container.db.postDao()
    private val commentDao get() = container.db.commentDao()

    @Synchronized
    fun start(uid: String) {
        if (!container.firebase.isConfigured) return
        if (currentUid == uid && registrations.isNotEmpty()) return
        stop()
        currentUid = uid

        register(db.collection(USERS).document(uid).addSnapshotListener { snap, error ->
            if (error == null && snap != null) {
                onUserDoc(snap)
                // My role and users/{uid}.groupIds decide which event queries the rules accept.
                val role = snap.toUserEntity()?.role
                if (role != null) {
                    syncEventListeners(uid, role == Role.ADMIN, snap.groupIds())
                    syncPostListeners(uid, role == Role.ADMIN)
                }
            }
        })

        register(
            db.collection(FRIENDSHIPS).whereArrayContains("users", uid).addSnapshotListener { snap, error ->
                if (error == null && snap != null) onFriendships(uid, snap)
            },
        )

        // Metadata changes included: we must know when a group created / joined offline reaches the server,
        // because its messages can only be read once the server sees me in memberIds.
        register(
            db.collection(GROUPS).whereArrayContains("memberIds", uid)
                .addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                    if (error == null && snap != null) onGroups(uid, snap)
                },
        )

        // Live positions (phase 6): the only query shape the rules accept is audience array-contains me.
        register(
            db.collection(LOCATIONS).whereArrayContains("audience", uid).addSnapshotListener { snap, error ->
                if (error == null && snap != null) onLocations(uid, snap)
            },
        )
    }

    @Synchronized
    fun stop() {
        registrations.forEach { it.remove() }
        registrations.clear()
        peopleListeners.values.forEach { it.remove() }
        peopleListeners.clear()
        groupListeners.values.forEach { it.remove() }
        groupListeners.clear()
        eventListeners.forEach { it.remove() }
        eventListeners.clear()
        eventGroupListeners.forEach { it.remove() }
        eventGroupListeners.clear()
        eventsAsAdmin = null
        eventGroupIds = null
        postListeners.forEach { it.remove() }
        postListeners.clear()
        postsAsAdmin = null
        currentUid = null
        generation++
    }

    private fun register(reg: ListenerRegistration) {
        registrations += reg
    }

    // ---------------------------------------------------------------- users and friends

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

    // ---------------------------------------------------------------- groups

    private fun onGroups(myUid: String, snap: QuerySnapshot) {
        val remote = snap.documents.mapNotNull { it.toGroupEntity() }
        val removed = snap.documentChanges
            .filter { it.type == DocumentChange.Type.REMOVED }
            .mapNotNull { it.document.toGroupEntity() }
        val fullSync = !snap.metadata.isFromCache

        writeRoom {
            removed.forEach { dropGroupLocally(myUid, it) }
            remote.forEach { upsertGroupIfNewer(it) }
            if (fullSync) {
                // A server snapshot is complete: a group of mine missing from it means I left or was removed.
                val remoteIds = remote.map { it.id }.toSet()
                groupDao.getAll()
                    .filter { myUid in it.memberIds && it.id !in remoteIds }
                    .forEach { dropGroupLocally(myUid, it) }
            }
        }

        // Only listen to a group once the server knows I am a member (no pending local write), otherwise the
        // messages query is refused by the rules. Groups already followed stay followed.
        val allIds = snap.documents.map { it.id }.toSet()
        val confirmed = snap.documents.filter { !it.metadata.hasPendingWrites() }.map { it.id }.toSet()
        syncGroupListeners(myUid, confirmed + (attachedGroupIds() intersect allIds))
    }

    @Synchronized
    private fun attachedGroupIds(): Set<String> = groupListeners.keys.toSet()

    @Synchronized
    private fun isAttached(gid: String): Boolean = gid in groupListeners

    @Synchronized
    private fun syncGroupListeners(myUid: String, gids: Set<String>) {
        if (currentUid != myUid) return
        (groupListeners.keys - gids).forEach { groupListeners.remove(it)?.remove() }
        (gids - groupListeners.keys).forEach { gid -> groupListeners[gid] = attachGroup(myUid, gid) }
    }

    /** A listener was refused (e.g. I was just removed): detach; the next groups snapshot decides again. */
    @Synchronized
    private fun detachGroup(gid: String) {
        groupListeners.remove(gid)?.remove()
    }

    private fun attachGroup(myUid: String, gid: String): GroupListeners {
        val groupRef = db.collection(GROUPS).document(gid)

        val members = groupRef.collection(MEMBERS).addSnapshotListener { snap, error ->
            when {
                error != null -> detachGroup(gid)
                snap != null -> onMembers(gid, snap)
            }
        }

        var serverSnapshotSeen = false
        val messages = groupRef.collection(MESSAGES)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(MESSAGES_LIMIT)
            .addSnapshotListener { snap, error ->
                when {
                    error != null -> detachGroup(gid)
                    snap != null -> {
                        onMessages(gid, snap)
                        if (serverSnapshotSeen) notifyNewMessages(myUid, snap)
                        if (!snap.metadata.isFromCache) serverSnapshotSeen = true
                    }
                }
            }
        return GroupListeners(members, messages)
    }

    private fun onMembers(gid: String, snap: QuerySnapshot) {
        val remote = snap.documents.mapNotNull { it.toGroupMemberEntity() }
        val removedUids = snap.documentChanges
            .filter { it.type == DocumentChange.Type.REMOVED }
            .map { it.document.id }
        val fullSync = !snap.metadata.isFromCache

        writeRoom {
            if (!isAttached(gid)) return@writeRoom // I left meanwhile: do not bring the rows back
            removedUids.forEach { groupDao.deleteMember(gid, it) }
            for (m in remote) {
                val local = groupDao.getMember(gid, m.uid)
                if (local == null || m.updatedAt >= local.updatedAt) groupDao.upsertMember(m)
            }
            if (fullSync) {
                val remoteUids = remote.map { it.uid }.toSet()
                groupDao.getMembersByGroup(gid)
                    .filter { it.uid !in remoteUids }
                    .forEach { groupDao.deleteMember(gid, it.uid) }
            }
        }
    }

    /**
     * Messages are only upserted: a REMOVED change on a "last 100" query usually means an old message left
     * the window, not that it was deleted.
     */
    private fun onMessages(gid: String, snap: QuerySnapshot) {
        val remote = snap.documents.mapNotNull { it.toMessageEntity() }
        writeRoom {
            if (!isAttached(gid)) return@writeRoom
            for (m in remote) {
                val local = messageDao.getById(m.id)
                if (local == null || m.updatedAt >= local.updatedAt) messageDao.upsert(m)
            }
        }
    }

    private fun notifyNewMessages(myUid: String, snap: QuerySnapshot) {
        val callback = newMessageListener ?: return
        snap.documentChanges
            .filter { it.type == DocumentChange.Type.ADDED && !it.document.metadata.hasPendingWrites() }
            .mapNotNull { it.document.toMessageEntity() }
            .filter { it.senderId != myUid }
            .sortedBy { it.createdAt }
            .forEach { callback(it) }
    }

    // ---------------------------------------------------------------- events

    /**
     * (Re)attaches the event listeners for my role and my group ids. Nothing changes when both are the same
     * as last time, so a profile edit does not restart them.
     */
    @Synchronized
    private fun syncEventListeners(myUid: String, admin: Boolean, groupIds: List<String>) {
        if (currentUid != myUid) return
        val events = db.collection(EVENTS)
        if (eventsAsAdmin != admin) {
            eventListeners.forEach { it.remove() }
            eventListeners.clear()
            eventGroupListeners.forEach { it.remove() }
            eventGroupListeners.clear()
            eventGroupIds = null
            eventsAsAdmin = admin
            val queries = if (admin) {
                listOf(EventRepo.upcoming(events))
            } else {
                listOf(
                    EventRepo.upcoming(events.whereEqualTo("visibility", "PUBLIC")),
                    EventRepo.upcoming(events.whereEqualTo("organizerId", myUid)),
                    EventRepo.upcoming(events.whereArrayContains("participantIds", myUid)),
                )
            }
            queries.forEach { q ->
                eventListeners += q.addSnapshotListener { snap, e -> if (e == null && snap != null) onEvents(snap) }
            }
        }
        if (admin) return // the admin listener already covers every event

        val ids = groupIds.distinct().sorted()
        if (ids == eventGroupIds) return
        eventGroupListeners.forEach { it.remove() }
        eventGroupListeners.clear()
        eventGroupIds = ids
        ids.chunked(ARRAY_ANY_CHUNK).forEach { chunk ->
            eventGroupListeners += EventRepo.upcoming(events.whereArrayContainsAny("groupIds", chunk))
                .addSnapshotListener { snap, e -> if (e == null && snap != null) onEvents(snap) }
        }
    }

    /**
     * Events are only upserted (last-write-wins): a REMOVED change usually means the event left this query
     * (I left it, it became private...), not that it was deleted.
     */
    private fun onEvents(snap: QuerySnapshot) {
        val remote = snap.documents.mapNotNull { it.toEventEntity() }
        if (remote.isEmpty()) return
        writeRoom { remote.forEach { upsertEventIfNewer(it) } }
    }

    // ---------------------------------------------------------------- locations

    /**
     * Positions shared with me -> Room (last-write-wins on updatedAt). REMOVED means the owner went ghost
     * (document deleted) or took me out of the audience: the marker must disappear.
     */
    private fun onLocations(myUid: String, snap: QuerySnapshot) {
        val removed = snap.documentChanges
            .filter { it.type == DocumentChange.Type.REMOVED }
            .map { it.document.id }
        val remote = snap.documents.filter { it.id != myUid }.mapNotNull { it.toFriendLocationEntity() }
        if (removed.isEmpty() && remote.isEmpty()) return
        writeRoom {
            removed.forEach { locationDao.delete(it) }
            for (l in remote) {
                val local = locationDao.getById(l.uid)
                if (local == null || l.updatedAt >= local.updatedAt) locationDao.upsert(l)
            }
        }
    }

    // ---------------------------------------------------------------- forum posts

    /** (Re)attaches the post listeners when my role changes (admin sees hidden posts too). */
    @Synchronized
    private fun syncPostListeners(myUid: String, admin: Boolean) {
        if (currentUid != myUid || postsAsAdmin == admin) return
        postListeners.forEach { it.remove() }
        postListeners.clear()
        postsAsAdmin = admin
        val queries = container.forumRepo.readableQueries(myUid, admin)
        queries.forEachIndexed { index, q ->
            // For a member, query 0 is "hidden == false": a REMOVED change there means hidden or deleted.
            // Query 1 is "my posts": REMOVED there means deleted. For the admin (one query), REMOVED = deleted.
            val visibleOnly = !admin && index == 0
            postListeners += q.addSnapshotListener { snap, e ->
                if (e == null && snap != null) onPosts(myUid, snap, visibleOnly)
            }
        }
    }

    /**
     * Posts -> Room, last-write-wins on updatedAt, keeping likedByMe (local only). Posts that are new in Room
     * and already liked by someone get their likedByMe read from posts/{pid}/likes/{myUid}.
     */
    private fun onPosts(myUid: String, snap: QuerySnapshot, visibleOnly: Boolean) {
        val removed = snap.documentChanges
            .filter { it.type == DocumentChange.Type.REMOVED }
            .mapNotNull { it.document.toPostEntity() }
            // My own posts are handled by the "my posts" listener (a hidden post of mine stays in Room).
            .filter { !(visibleOnly && it.authorId == myUid) }
            .map { it.id }
        val remote = snap.documents.mapNotNull { it.toPostEntity() }
        if (removed.isEmpty() && remote.isEmpty()) return
        writeRoom {
            removed.forEach {
                postDao.delete(it)
                commentDao.deleteByPost(it)
            }
            val newLiked = mutableListOf<String>()
            for (p in remote) {
                val local = postDao.getById(p.id)
                if (local == null) {
                    postDao.upsert(p)
                    if (p.likeCount > 0) newLiked += p.id
                } else if (p.updatedAt >= local.updatedAt) {
                    postDao.upsert(p.copy(likedByMe = local.likedByMe))
                }
            }
            if (newLiked.isNotEmpty()) refreshLikedFlags(myUid, newLiked)
        }
    }

    /** Network reads outside the Room mutex, then one small Room write. */
    private fun refreshLikedFlags(myUid: String, postIds: List<String>) {
        container.appScope.launch(Dispatchers.IO) {
            val liked = try {
                container.forumRepo.likedPostIds(myUid, postIds)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            val likedIds = liked.filterValues { it == true }.keys
            if (likedIds.isEmpty()) return@launch
            writeRoom {
                likedIds.forEach { id ->
                    val local: PostEntity = postDao.getById(id) ?: return@forEach
                    if (!local.likedByMe) postDao.setLiked(id, true, local.likeCount)
                }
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

    private suspend fun upsertEventIfNewer(remote: EventEntity) {
        val local = eventDao.getById(remote.id)
        if (local == null || remote.updatedAt >= local.updatedAt) eventDao.upsert(remote)
    }

    private suspend fun upsertGroupIfNewer(remote: GroupEntity) {
        val local = groupDao.getById(remote.id)
        if (local == null || remote.updatedAt >= local.updatedAt) groupDao.upsert(remote)
    }

    /**
     * I am no longer in [group]: its members and chat are not readable any more, so they are cleared.
     * A public group stays in Room (without me) for the discovery list; a private one is deleted.
     */
    private suspend fun dropGroupLocally(myUid: String, group: GroupEntity) {
        groupDao.deleteMembersOfGroup(group.id)
        messageDao.deleteByGroup(group.id)
        val local = groupDao.getById(group.id) ?: group
        if (local.isPublic) {
            if (myUid in local.memberIds) {
                groupDao.upsert(
                    local.copy(
                        memberIds = local.memberIds - myUid,
                        memberCount = (local.memberCount - 1).coerceAtLeast(0),
                    ),
                )
            }
        } else {
            groupDao.delete(group.id)
        }
    }

    private companion object {
        const val USERS = "users"
        const val FRIENDSHIPS = "friendships"
        const val GROUPS = "groups"
        const val MEMBERS = "members"
        const val MESSAGES = "messages"
        const val MESSAGES_LIMIT = 100L
        const val EVENTS = "events"
        const val ARRAY_ANY_CHUNK = 10
        const val LOCATIONS = "locations"
    }
}

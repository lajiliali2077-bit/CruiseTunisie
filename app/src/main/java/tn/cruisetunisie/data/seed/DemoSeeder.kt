package tn.cruisetunisie.data.seed

import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.mappers.toMap

/**
 * Seeds the demo data (SPEC §5.10) on demo login. Idempotent: fixed "demo_" ids, and every document is written
 * only if it does not exist yet (read first). Room is filled first so the UI shows data immediately (also in local
 * mode, without Firebase). Every item is wrapped: a failure is logged and skipped, seeding never breaks the login.
 */
class DemoSeeder(private val container: AppContainer) {

    private val mutex = Mutex()

    /**
     * Room is seeded before returning (the UI has data at once); the Firestore part runs in the background on
     * container.appScope so the demo login is not blocked by ~60 network round trips.
     */
    suspend fun seedIfNeeded(user: UserEntity) {
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) { mutex.withLock { step("room") { seedRoom(user, now) } } }
        if (container.firebase.isConfigured) {
            container.appScope.launch(Dispatchers.IO) { mutex.withLock { step("remote") { seedRemote(user, now) } } }
        }
    }

    /** Runs independent seeding items concurrently (each one is still failure-isolated by [step]). */
    private suspend fun <T> parallelSteps(label: String, items: List<T>, block: suspend (T) -> Unit) = coroutineScope {
        items.map { item -> async { step("$label $item") { block(item) } } }.awaitAll()
    }

    // ------------------------------------------------------------------ Room (local cache, immediate UI)

    private suspend fun seedRoom(user: UserEntity, now: Long) {
        val db = container.db
        DemoData.friendUsers(now).forEach { u -> step("room user ${u.uid}") { if (db.userDao().getById(u.uid) == null) db.userDao().upsert(u) } }
        // Positions are refreshed on every demo login so the map shows "il y a quelques minutes".
        step("room locations") { db.friendLocationDao().upsertAll(DemoData.friendLocations(now)) }

        DemoData.groups(now).forEach { g ->
            step("room group ${g.id}") {
                val base = db.groupDao().getById(g.id) ?: g
                val joined = if (user.uid in base.memberIds) {
                    base
                } else {
                    base.copy(memberIds = base.memberIds + user.uid, memberCount = base.memberCount + 1, updatedAt = now)
                }
                db.groupDao().upsert(joined)
            }
        }
        DemoData.groupMembers(now).forEach { m ->
            step("room member ${m.groupId}/${m.uid}") {
                if (db.groupDao().getMember(m.groupId, m.uid) == null) db.groupDao().upsertMember(m)
            }
        }
        DemoData.GROUPS_TO_JOIN.forEach { gid ->
            step("room self member $gid") {
                if (db.groupDao().getMember(gid, user.uid) == null) db.groupDao().upsertMember(selfMember(gid, user, now))
            }
        }
        DemoData.friendshipsFor(user.uid, now).forEach { f ->
            step("room friendship ${f.id}") { if (db.friendshipDao().getById(f.id) == null) db.friendshipDao().upsert(f) }
        }
        DemoData.events(now).forEach { e ->
            step("room event ${e.id}") { if (db.eventDao().getById(e.id) == null) db.eventDao().upsert(e) }
        }
        DemoData.posts(now).forEach { p ->
            step("room post ${p.id}") { if (db.postDao().getById(p.id) == null) db.postDao().upsert(p) }
        }
        DemoData.comments(now).forEach { c ->
            step("room comment ${c.id}") { if (db.commentDao().getById(c.id) == null) db.commentDao().upsert(c) }
        }
        DemoData.messages(now).forEach { m ->
            step("room message ${m.id}") { if (db.messageDao().getById(m.id) == null) db.messageDao().upsert(m) }
        }
    }

    private fun selfMember(gid: String, user: UserEntity, now: Long) =
        GroupMemberEntity(gid, user.uid, GroupRole.MEMBER, user.displayName, joinedAt = now, updatedAt = now)

    // ------------------------------------------------------------------ Firestore

    private suspend fun seedRemote(user: UserEntity, now: Long) {
        val fs: FirebaseFirestore = container.firestore.db
        val uid = user.uid

        // 1. Demo friends: users/{uid} + usernames/{username}.
        parallelSteps("friend", DemoData.friendUsers(now)) { u ->
            step("user ${u.uid}") {
                val ref = fs.collection(USERS).document(u.uid)
                if (!ref.get().await().exists()) {
                    ref.set(u.toMap() + ("groupIds" to DemoData.groupIdsOf(u.uid))).await()
                }
            }
            step("username ${u.username}") {
                val ref = fs.collection(USERNAMES).document(u.username)
                if (!ref.get().await().exists()) ref.set(mapOf("uid" to u.uid)).await()
            }
        }

        // 2. Groups with their demo members (one batch per group, only when the group is new).
        val members = DemoData.groupMembers(now).groupBy { it.groupId }
        parallelSteps("group", DemoData.groups(now)) { g ->
            step("group ${g.id}") {
                val ref = fs.collection(GROUPS).document(g.id)
                if (!ref.get().await().exists()) {
                    val batch = fs.batch()
                    batch.set(ref, g.toMap())
                    members[g.id].orEmpty().forEach { m -> batch.set(ref.collection(MEMBERS).document(m.uid), m.toMap()) }
                    batch.commit().await()
                }
            }
        }

        // 3. The current user joins the 3 groups. Same batch: memberIds/memberCount, members/{uid}, and
        //    users/{uid}.groupIds with the gid appended LAST (the rules check it with existsAfter()).
        DemoData.GROUPS_TO_JOIN.forEach { gid ->
            step("join $gid") {
                val ref = fs.collection(GROUPS).document(gid)
                val snap = ref.get().await()
                val memberIds = (snap.get("memberIds") as? List<*>).orEmpty()
                if (snap.exists() && uid !in memberIds) {
                    val batch = fs.batch()
                    batch.update(
                        ref,
                        mapOf(
                            "memberIds" to FieldValue.arrayUnion(uid),
                            "memberCount" to FieldValue.increment(1),
                            "updatedAt" to now,
                        ),
                    )
                    batch.set(ref.collection(MEMBERS).document(uid), selfMember(gid, user, now).toMap())
                    batch.update(fs.collection(USERS).document(uid), "groupIds", FieldValue.arrayUnion(gid))
                    batch.commit().await()
                }
            }
        }

        // 4. Accepted friendships with demo_friend_1..3.
        parallelSteps("friendship", DemoData.friendshipsFor(uid, now)) { f ->
            step("friendship ${f.id}") {
                val ref = fs.collection(FRIENDSHIPS).document(f.id)
                if (!ref.get().await().exists()) ref.set(f.toMap()).await()
            }
        }

        // 5. Positions: merge write (create or refresh) that adds the current user to the audience.
        //    No read first: a location is only readable by its audience, which may not contain us yet.
        parallelSteps("location", DemoData.friendLocations(now)) { loc ->
            step("location ${loc.uid}") {
                fs.collection(LOCATIONS).document(loc.uid)
                    .set(loc.toMap() + ("audience" to FieldValue.arrayUnion(uid)), SetOptions.merge())
                    .await()
            }
        }

        // 6. Events.
        parallelSteps("event", DemoData.events(now)) { e ->
            step("event ${e.id}") {
                val ref = fs.collection(EVENTS).document(e.id)
                if (!ref.get().await().exists()) ref.set(e.toMap()).await()
            }
        }

        // 7. Posts with their comments (one batch per new post).
        val comments = DemoData.comments(now).groupBy { it.postId }
        parallelSteps("post", DemoData.posts(now)) { p ->
            step("post ${p.id}") {
                val ref = fs.collection(POSTS).document(p.id)
                if (!ref.get().await().exists()) {
                    val batch = fs.batch()
                    batch.set(ref, p.toMap())
                    comments[p.id].orEmpty().forEach { c -> batch.set(ref.collection(COMMENTS).document(c.id), c.toMap()) }
                    batch.commit().await()
                }
            }
        }

        // 8. A few group chat messages (readable now that the user is a member).
        parallelSteps("message", DemoData.messages(now)) { m ->
            step("message ${m.id}") {
                val ref = fs.collection(GROUPS).document(m.groupId).collection(MESSAGES).document(m.id)
                if (!ref.get().await().exists()) ref.set(m.toMap()).await()
            }
        }
    }

    /** Runs one seeding item; any failure is logged and ignored (cancellation is still propagated). */
    private suspend fun step(label: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Demo seed step failed: $label", e)
        }
    }

    private companion object {
        const val TAG = "DemoSeeder"
        const val USERS = "users"
        const val USERNAMES = "usernames"
        const val GROUPS = "groups"
        const val MEMBERS = "members"
        const val MESSAGES = "messages"
        const val FRIENDSHIPS = "friendships"
        const val LOCATIONS = "locations"
        const val EVENTS = "events"
        const val POSTS = "posts"
        const val COMMENTS = "comments"
    }
}

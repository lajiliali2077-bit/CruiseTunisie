package tn.cruisetunisie.data.repo

import android.net.Uri
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.GroupLogic
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.local.entities.MessageEntity
import tn.cruisetunisie.data.remote.FirebaseErrors
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.data.remote.mappers.toGroupEntity
import tn.cruisetunisie.data.remote.mappers.toMap
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Cruise groups (SPEC §5.2). Reads come from Room only (fed by RemoteListeners and [refreshPublicGroups]).
 * Writes: Room first (the screen updates at once), then ONE Firestore batch so that the group document,
 * the members/{uid} document and users/{uid}.groupIds always change together, as firestore.rules require.
 * Offline, the batch stays queued in Firestore's local cache and is sent when the network returns;
 * if the rules refuse it, Room is rolled back and a French error is returned.
 * Local mode (no google-services.json): Room only.
 */
class GroupRepo(private val container: AppContainer) {

    private val groupDao get() = container.db.groupDao()
    private val messageDao get() = container.db.messageDao()
    private val userDao get() = container.db.userDao()
    private val online get() = container.firebase.isConfigured
    private val fs get() = container.firestore.db

    // ---------------------------------------------------------------- reads

    /** Groups I belong to, most recently active first. */
    fun observeMyGroups(uid: String): Flow<List<GroupEntity>> =
        groupDao.observeAll().map { all ->
            all.filter { uid in it.memberIds }.sortedByDescending { it.updatedAt }
        }.distinctUntilChanged()

    /** Public groups for the discovery list (biggest first). Search is applied by the UI with GroupLogic.search. */
    fun observePublicGroups(): Flow<List<GroupEntity>> =
        groupDao.observeAll().map { all -> GroupLogic.sortForDiscovery(all.filter { it.isPublic }) }
            .distinctUntilChanged()

    /** Downloads up to 50 public groups into Room (last-write-wins on updatedAt). */
    suspend fun refreshPublicGroups(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!online) return@withContext Result.Success(Unit)
        try {
            val snap = withTimeout(REMOTE_TIMEOUT_MS) {
                fs.collection(GROUPS).whereEqualTo("isPublic", true).limit(PUBLIC_LIMIT).get().await()
            }
            snap.documents.mapNotNull { it.toGroupEntity() }.forEach { upsertGroupIfNewer(it) }
            Result.Success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.Failure(R.string.error_network, e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.Failure(FirebaseErrors.messageFor(e), e)
        }
    }

    fun observeGroup(gid: String): Flow<GroupEntity?> = groupDao.observeById(gid)

    /** Owner, moderators, then members, by name. */
    fun observeMembers(gid: String): Flow<List<GroupMemberEntity>> =
        groupDao.observeMembersByGroup(gid).map { GroupLogic.sortMembers(it) }

    /** My role in the group, or null if I am not a member. The owner is recognised even before members sync. */
    fun observeMyRole(gid: String, uid: String): Flow<GroupRole?> =
        combine(groupDao.observeById(gid), groupDao.observeMembersByGroup(gid)) { group, members ->
            members.firstOrNull { it.uid == uid }?.role
                ?: when {
                    group == null -> null
                    group.ownerId == uid -> GroupRole.OWNER
                    uid in group.memberIds -> GroupRole.MEMBER
                    else -> null
                }
        }.distinctUntilChanged()

    // ---------------------------------------------------------------- create / join / leave

    /** Creates the group with me as OWNER and returns its id. The cover is uploaded first (optional). */
    suspend fun createGroup(
        name: String,
        description: String,
        isPublic: Boolean,
        coverUri: Uri?,
        onProgress: (Int) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return@withContext Result.Failure(R.string.group_error_name_required)

        val coverUrl = if (coverUri != null) {
            when (val up = container.mediaStorage.upload(coverUri, MediaKind.IMAGE, onProgress)) {
                is Result.Success -> up.data
                is Result.Failure -> return@withContext up
            }
        } else {
            null
        }

        val now = System.currentTimeMillis()
        val gid = if (online) fs.collection(GROUPS).document().id else UUID.randomUUID().toString()
        val group = GroupEntity(
            id = gid,
            name = cleanName,
            description = description.trim(),
            coverUrl = coverUrl,
            ownerId = uid,
            isPublic = isPublic,
            inviteCode = uniqueInviteCode(),
            memberIds = listOf(uid),
            memberCount = 1,
            updatedAt = now,
        )
        val owner = GroupMemberEntity(
            groupId = gid,
            uid = uid,
            role = GroupRole.OWNER,
            displayName = myName(uid),
            joinedAt = now,
            updatedAt = now,
        )
        groupDao.upsert(group)
        groupDao.upsertMember(owner)
        if (!online) return@withContext Result.Success(gid)

        val batch = fs.batch()
        batch.set(fs.document("$GROUPS/$gid"), group.toMap())
        batch.set(fs.document("$GROUPS/$gid/$MEMBERS/$uid"), owner.toMap())
        batch.update(fs.document("$USERS/$uid"), mapOf(GROUP_IDS to FieldValue.arrayUnion(gid)))
        commit(batch) {
            groupDao.deleteMembersOfGroup(gid)
            groupDao.delete(gid)
        }.let { if (it is Result.Failure) it else Result.Success(gid) }
    }

    /** Joins a public group, or any group whose invite code I have. Already a member: nothing to do. */
    suspend fun joinGroup(gid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val group = freshGroup(gid) ?: return@withContext Result.Failure(R.string.group_error_not_found)
        if (uid in group.memberIds) {
            groupDao.upsert(group)
            return@withContext Result.Success(Unit)
        }

        val now = System.currentTimeMillis()
        val joined = group.copy(memberIds = group.memberIds + uid, memberCount = group.memberCount + 1, updatedAt = now)
        val me = GroupMemberEntity(
            groupId = gid,
            uid = uid,
            role = GroupRole.MEMBER,
            displayName = myName(uid),
            joinedAt = now,
            updatedAt = now,
        )
        groupDao.upsert(joined)
        groupDao.upsertMember(me)
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        batch.update(
            fs.document("$GROUPS/$gid"),
            mapOf(
                "memberIds" to FieldValue.arrayUnion(uid),
                "memberCount" to FieldValue.increment(1L),
                "updatedAt" to now,
            ),
        )
        batch.set(fs.document("$GROUPS/$gid/$MEMBERS/$uid"), me.toMap())
        // arrayUnion appends gid LAST, which is what the users rule (validGroupIdsChange) expects.
        batch.update(fs.document("$USERS/$uid"), mapOf(GROUP_IDS to FieldValue.arrayUnion(gid)))
        commit(batch) {
            groupDao.deleteMember(gid, uid)
            groupDao.upsert(group)
        }
    }

    /** Finds the group by invite code (Firestore, or Room in local mode), joins it and returns its id. */
    suspend fun joinByCode(code: String): Result<String> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val clean = GroupLogic.normalizeCode(code)
        if (!GroupLogic.isValidCode(clean)) return@withContext Result.Failure(R.string.group_error_code_invalid)

        val group: GroupEntity? = if (online) {
            try {
                val snap = withTimeout(REMOTE_TIMEOUT_MS) {
                    fs.collection(GROUPS).whereEqualTo("inviteCode", clean).limit(1).get().await()
                }
                snap.documents.firstOrNull()?.toGroupEntity()
            } catch (e: TimeoutCancellationException) {
                groupDao.getByInviteCode(clean) ?: return@withContext Result.Failure(R.string.error_network, e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } else {
            groupDao.getByInviteCode(clean)
        }
        if (group == null) return@withContext Result.Failure(R.string.group_error_code_not_found)

        upsertGroupIfNewer(group)
        when (val joined = joinGroup(group.id)) {
            is Result.Success -> Result.Success(group.id)
            is Result.Failure -> joined
        }
    }

    /** Leaves the group. The owner cannot leave (GroupLogic.canLeave). Local chat and members are cleared. */
    suspend fun leaveGroup(gid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uid = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val group = groupDao.getById(gid) ?: return@withContext Result.Failure(R.string.group_error_not_found)
        val role = groupDao.getMember(gid, uid)?.role
            ?: when {
                group.ownerId == uid -> GroupRole.OWNER
                uid in group.memberIds -> GroupRole.MEMBER
                else -> null
            }
        if (role == null) return@withContext Result.Failure(R.string.group_error_not_member)
        if (group.ownerId == uid || !GroupLogic.canLeave(role)) {
            return@withContext Result.Failure(R.string.group_error_owner_cannot_leave)
        }

        val now = System.currentTimeMillis()
        val members = groupDao.getMembersByGroup(gid)
        val messages: List<MessageEntity> = messageDao.observeByGroup(gid).first()
        val left = group.copy(
            memberIds = group.memberIds - uid,
            memberCount = (group.memberCount - 1).coerceAtLeast(0),
            updatedAt = now,
        )
        // I no longer receive this group's members and chat: clear them. A public group stays in discovery.
        groupDao.deleteMembersOfGroup(gid)
        messageDao.deleteByGroup(gid)
        if (group.isPublic) groupDao.upsert(left) else groupDao.delete(gid)
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        batch.update(
            fs.document("$GROUPS/$gid"),
            mapOf(
                "memberIds" to FieldValue.arrayRemove(uid),
                "memberCount" to FieldValue.increment(-1L),
                "updatedAt" to now,
            ),
        )
        batch.delete(fs.document("$GROUPS/$gid/$MEMBERS/$uid"))
        batch.update(fs.document("$USERS/$uid"), mapOf(GROUP_IDS to FieldValue.arrayRemove(gid)))
        commit(batch) {
            groupDao.upsert(group)
            groupDao.upsertMembers(members)
            messageDao.upsertAll(messages)
        }
    }

    // ---------------------------------------------------------------- member management

    /** Promote to moderator or back to member. Owner only; the OWNER role is never given or taken here. */
    suspend fun setMemberRole(gid: String, uid: String, role: GroupRole): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val me = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        if (!RolePolicy.canPromote(myRole(gid, me))) {
            return@withContext Result.Failure(R.string.group_error_cannot_change_role)
        }
        val target = groupDao.getMember(gid, uid) ?: return@withContext Result.Failure(R.string.group_error_not_member)
        if (role == GroupRole.OWNER || target.role == GroupRole.OWNER) {
            return@withContext Result.Failure(R.string.group_error_cannot_change_role)
        }
        if (target.role == role) return@withContext Result.Success(Unit)

        val now = System.currentTimeMillis()
        groupDao.upsertMember(target.copy(role = role, updatedAt = now))
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        batch.update(fs.document("$GROUPS/$gid/$MEMBERS/$uid"), mapOf("role" to role.name, "updatedAt" to now))
        commit(batch) { groupDao.upsertMember(target) }
    }

    /**
     * Removes a member (owner: anyone but himself; moderator: plain members). Deletes members/{uid} and takes
     * the uid out of the group. The removed user's own users/{uid}.groupIds cannot be edited by someone else
     * (rules): it keeps a stale id, which is harmless because every group read checks memberIds.
     */
    suspend fun removeMember(gid: String, uid: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val me = myUid() ?: return@withContext Result.Failure(R.string.error_permission_denied)
        val group = groupDao.getById(gid) ?: return@withContext Result.Failure(R.string.group_error_not_found)
        val target = groupDao.getMember(gid, uid)
        val targetRole = target?.role ?: if (uid == group.ownerId) GroupRole.OWNER else GroupRole.MEMBER
        if (uid == me || !GroupLogic.canRemove(myRole(gid, me), targetRole)) {
            return@withContext Result.Failure(R.string.group_error_cannot_remove)
        }

        val now = System.currentTimeMillis()
        groupDao.deleteMember(gid, uid)
        if (uid in group.memberIds) {
            groupDao.upsert(
                group.copy(
                    memberIds = group.memberIds - uid,
                    memberCount = (group.memberCount - 1).coerceAtLeast(0),
                    updatedAt = now,
                ),
            )
        }
        if (!online) return@withContext Result.Success(Unit)

        val batch = fs.batch()
        batch.delete(fs.document("$GROUPS/$gid/$MEMBERS/$uid"))
        if (uid in group.memberIds) {
            batch.update(
                fs.document("$GROUPS/$gid"),
                mapOf(
                    "memberIds" to FieldValue.arrayRemove(uid),
                    "memberCount" to FieldValue.increment(-1L),
                    "updatedAt" to now,
                ),
            )
        }
        commit(batch) {
            target?.let { groupDao.upsertMember(it) }
            groupDao.upsert(group)
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun myUid(): String? = container.authRepo.currentSession.value?.uid

    private suspend fun myName(uid: String): String = userDao.getById(uid)?.displayName.orEmpty()

    private suspend fun myRole(gid: String, uid: String): GroupRole? =
        groupDao.getMember(gid, uid)?.role
            ?: groupDao.getById(gid)?.takeIf { it.ownerId == uid }?.let { GroupRole.OWNER }

    /** Room copy, refreshed from Firestore when reachable (so memberIds is up to date before a join). */
    private suspend fun freshGroup(gid: String): GroupEntity? {
        val local = groupDao.getById(gid)
        if (!online) return local
        return try {
            val remote = withTimeout(REMOTE_TIMEOUT_MS) { container.firestore.get("$GROUPS/$gid") }?.toGroupEntity()
            remote ?: local
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) local else throw e
        } catch (_: Exception) {
            local
        }
    }

    private suspend fun upsertGroupIfNewer(remote: GroupEntity) {
        val local = groupDao.getById(remote.id)
        if (local == null || remote.updatedAt >= local.updatedAt) groupDao.upsert(remote)
    }

    /** A random code that no known group uses yet (checked in Room, and in Firestore when reachable). */
    private suspend fun uniqueInviteCode(): String {
        repeat(MAX_CODE_ATTEMPTS) {
            val code = GroupLogic.newInviteCode()
            if (groupDao.getByInviteCode(code) != null) return@repeat
            if (!online) return code
            val taken = try {
                withTimeout(REMOTE_TIMEOUT_MS) {
                    fs.collection(GROUPS).whereEqualTo("inviteCode", code).limit(1).get().await()
                }.isEmpty.not()
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) false else throw e
            } catch (_: Exception) {
                false
            }
            if (!taken) return code
        }
        return GroupLogic.newInviteCode()
    }

    /**
     * Commits [batch] with a short timeout. Timeout or network down: the batch stays queued in Firestore's
     * local cache (offline persistence) and is pushed later, so the optimistic Room state is kept.
     * Refused (rules, not found...): [rollback] Room and return a French error.
     */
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

    private companion object {
        const val GROUPS = "groups"
        const val MEMBERS = "members"
        const val USERS = "users"
        const val GROUP_IDS = "groupIds"
        const val REMOTE_TIMEOUT_MS = 5_000L
        const val PUBLIC_LIMIT = 50L
        const val MAX_CODE_ATTEMPTS = 5
    }
}

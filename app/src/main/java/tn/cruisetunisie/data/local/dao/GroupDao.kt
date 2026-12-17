package tn.cruisetunisie.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity

/** Groups and their members (members live in their own table, keyed by groupId + uid). */
@Dao
interface GroupDao {
    // ---- Groups ----
    @Query("SELECT * FROM cruise_groups ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM cruise_groups WHERE id = :id")
    fun observeById(id: String): Flow<GroupEntity?>

    @Query("SELECT * FROM cruise_groups WHERE id = :id")
    suspend fun getById(id: String): GroupEntity?

    @Query("SELECT * FROM cruise_groups WHERE inviteCode = :code LIMIT 1")
    suspend fun getByInviteCode(code: String): GroupEntity?

    @Query("SELECT * FROM cruise_groups")
    suspend fun getAll(): List<GroupEntity>

    @Upsert
    suspend fun upsert(entity: GroupEntity)

    @Upsert
    suspend fun upsertAll(list: List<GroupEntity>)

    @Query("DELETE FROM cruise_groups WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM cruise_groups")
    suspend fun deleteAll()

    // ---- Members ----
    @Query("SELECT * FROM group_members WHERE groupId = :groupId ORDER BY joinedAt ASC")
    fun observeMembersByGroup(groupId: String): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId ORDER BY joinedAt ASC")
    suspend fun getMembersByGroup(groupId: String): List<GroupMemberEntity>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId AND uid = :uid")
    suspend fun getMember(groupId: String, uid: String): GroupMemberEntity?

    @Upsert
    suspend fun upsertMember(entity: GroupMemberEntity)

    @Upsert
    suspend fun upsertMembers(list: List<GroupMemberEntity>)

    @Query("DELETE FROM group_members WHERE groupId = :groupId AND uid = :uid")
    suspend fun deleteMember(groupId: String, uid: String)

    @Query("DELETE FROM group_members WHERE groupId = :groupId")
    suspend fun deleteMembersOfGroup(groupId: String)

    @Query("DELETE FROM group_members")
    suspend fun deleteAllMembers()
}

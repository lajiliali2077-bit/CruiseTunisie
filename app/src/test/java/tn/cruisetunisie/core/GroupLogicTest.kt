package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole
import kotlin.random.Random

class GroupLogicTest {

    private fun group(id: String, name: String, description: String = "", members: Int = 1) = GroupEntity(
        id = id,
        name = name,
        description = description,
        ownerId = "owner",
        isPublic = true,
        inviteCode = "ABCDEF",
        memberIds = List(members) { "u$it" },
        memberCount = members,
        updatedAt = 0L,
    )

    private fun member(uid: String, name: String, role: GroupRole) = GroupMemberEntity(
        groupId = "g",
        uid = uid,
        role = role,
        displayName = name,
        joinedAt = 0L,
        updatedAt = 0L,
    )

    // ---------------------------------------------------------------- invite codes

    @Test fun newInviteCode_isSixCharsFromAlphabet() {
        val random = Random(42)
        repeat(200) {
            val code = GroupLogic.newInviteCode(random)
            assertEquals(6, code.length)
            assertTrue(code, GroupLogic.isValidCode(code))
        }
    }

    @Test fun newInviteCode_neverUsesLookAlikes() {
        val random = Random(7)
        val all = (1..500).joinToString("") { GroupLogic.newInviteCode(random) }
        listOf('0', 'O', '1', 'I').forEach { assertFalse(all.contains(it)) }
    }

    @Test fun newInviteCode_variesBetweenCalls() {
        val random = Random(1)
        assertNotEquals(GroupLogic.newInviteCode(random), GroupLogic.newInviteCode(random))
    }

    @Test fun normalizeCode_trimsUppercasesAndRemovesSpaces() {
        assertEquals("ABC23X", GroupLogic.normalizeCode("  abc 23x "))
        assertEquals("ABCDEF", GroupLogic.normalizeCode("ab\tcd ef"))
    }

    @Test fun isValidCode_rejectsWrongLengthOrCharacters() {
        assertTrue(GroupLogic.isValidCode("KX7P2M"))
        assertFalse(GroupLogic.isValidCode("KX7P2"))
        assertFalse(GroupLogic.isValidCode("KX7P2MM"))
        assertFalse(GroupLogic.isValidCode("KX7P0M"))
        assertFalse(GroupLogic.isValidCode("kx7p2m"))
        assertFalse(GroupLogic.isValidCode(""))
    }

    // ---------------------------------------------------------------- search and sort

    @Test fun search_ignoresCaseAndAccents() {
        val groups = listOf(
            group("a", "Sortie Côtière", "Hammamet le dimanche"),
            group("b", "JDM Sousse", "Japonaises uniquement"),
        )
        assertEquals(listOf("a"), GroupLogic.search(groups, "cotiere").map { it.id })
        assertEquals(listOf("b"), GroupLogic.search(groups, "JAPONAISES").map { it.id })
        assertEquals(listOf("a"), GroupLogic.search(groups, "hammamet").map { it.id })
    }

    @Test fun search_blankQueryKeepsAll() {
        val groups = listOf(group("a", "A"), group("b", "B"))
        assertEquals(groups, GroupLogic.search(groups, "   "))
    }

    @Test fun search_noMatchReturnsEmpty() {
        assertTrue(GroupLogic.search(listOf(group("a", "Night Cruise")), "drift").isEmpty())
    }

    @Test fun sortForDiscovery_byMemberCountThenFrenchName() {
        val groups = listOf(
            group("small", "Alpha", members = 2),
            group("eclair", "Éclair", members = 10),
            group("big", "Zeta", members = 30),
            group("delta", "Delta", members = 10),
        )
        assertEquals(
            listOf("big", "delta", "eclair", "small"),
            GroupLogic.sortForDiscovery(groups).map { it.id },
        )
    }

    @Test fun sortMembers_ownerThenModeratorsThenMembersByName() {
        val members = listOf(
            member("m2", "Zied", GroupRole.MEMBER),
            member("mod", "Yassine", GroupRole.MODERATOR),
            member("m1", "Émna", GroupRole.MEMBER),
            member("own", "Walid", GroupRole.OWNER),
        )
        assertEquals(listOf("own", "mod", "m1", "m2"), GroupLogic.sortMembers(members).map { it.uid })
    }

    // ---------------------------------------------------------------- permissions

    @Test fun canRemove_ownerRemovesAnyoneButHimself() {
        assertTrue(GroupLogic.canRemove(GroupRole.OWNER, GroupRole.MODERATOR))
        assertTrue(GroupLogic.canRemove(GroupRole.OWNER, GroupRole.MEMBER))
        assertFalse(GroupLogic.canRemove(GroupRole.OWNER, GroupRole.OWNER))
    }

    @Test fun canRemove_moderatorRemovesMembersOnly() {
        assertTrue(GroupLogic.canRemove(GroupRole.MODERATOR, GroupRole.MEMBER))
        assertFalse(GroupLogic.canRemove(GroupRole.MODERATOR, GroupRole.MODERATOR))
        assertFalse(GroupLogic.canRemove(GroupRole.MODERATOR, GroupRole.OWNER))
    }

    @Test fun canRemove_memberAndOutsiderCannot() {
        assertFalse(GroupLogic.canRemove(GroupRole.MEMBER, GroupRole.MEMBER))
        assertFalse(GroupLogic.canRemove(null, GroupRole.MEMBER))
    }

    @Test fun canLeave_everyoneButOwner() {
        assertFalse(GroupLogic.canLeave(GroupRole.OWNER))
        assertTrue(GroupLogic.canLeave(GroupRole.MODERATOR))
        assertTrue(GroupLogic.canLeave(GroupRole.MEMBER))
        assertFalse(GroupLogic.canLeave(null))
    }
}

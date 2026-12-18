package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.GroupEntity

class LocationAudienceTest {

    private fun group(id: String, vararg members: String) = GroupEntity(
        id = id,
        name = id,
        description = "",
        ownerId = members.firstOrNull() ?: "",
        isPublic = false,
        inviteCode = "CODE$id",
        memberIds = members.toList(),
        memberCount = members.size,
        updatedAt = 0L,
    )

    @Test
    fun audienceIsUnionOfFriendsAndGroupCoMembers() {
        val result = LocationAudience.compute(
            myUid = "me",
            acceptedFriendUids = listOf("ali", "sara"),
            myGroups = listOf(group("g1", "me", "karim", "sara"), group("g2", "nour", "me")),
        )
        assertEquals(listOf("ali", "karim", "nour", "sara"), result)
    }

    @Test
    fun audienceNeverContainsMe() {
        val result = LocationAudience.compute("me", listOf("me", "ali"), listOf(group("g1", "me")))
        assertFalse("me" in result)
        assertEquals(listOf("ali"), result)
    }

    @Test
    fun audienceIsDistinctAndSorted() {
        val result = LocationAudience.compute(
            "me",
            listOf("zied", "ali", "zied"),
            listOf(group("g1", "me", "ali"), group("g2", "me", "ali", "zied")),
        )
        assertEquals(listOf("ali", "zied"), result)
    }

    @Test
    fun groupWithoutMeAddsNobody() {
        val result = LocationAudience.compute("me", emptyList(), listOf(group("public", "stranger", "other")))
        assertTrue(result.isEmpty())
    }

    @Test
    fun noFriendsNoGroupsGivesEmptyAudience() {
        assertTrue(LocationAudience.compute("me", emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun blankUidsAreIgnored() {
        assertEquals(listOf("ali"), LocationAudience.compute("me", listOf("", " ", "ali"), emptyList()))
    }
}

package tn.cruisetunisie.ui.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.repo.Relation
import tn.cruisetunisie.ui.friends.FriendsLogic.SearchAction

class FriendsLogicTest {

    @Test
    fun normalizeQuery_trimsAtSignAndLowercases() {
        assertEquals("yassine", FriendsLogic.normalizeQuery("  @Yassine "))
        assertEquals("", FriendsLogic.normalizeQuery(" @ "))
    }

    @Test
    fun isSearchable_needsTwoCharacters() {
        assertFalse(FriendsLogic.isSearchable(""))
        assertFalse(FriendsLogic.isSearchable("y"))
        assertTrue(FriendsLogic.isSearchable("ya"))
    }

    @Test
    fun actionFor_mapsEveryRelation() {
        assertEquals(SearchAction.ADD, FriendsLogic.actionFor(Relation.NONE))
        assertEquals(SearchAction.SENT, FriendsLogic.actionFor(Relation.REQUEST_SENT))
        assertEquals(SearchAction.ACCEPT, FriendsLogic.actionFor(Relation.REQUEST_RECEIVED))
        assertEquals(SearchAction.FRIEND, FriendsLogic.actionFor(Relation.FRIEND))
        assertTrue(SearchAction.ADD.enabled)
        assertTrue(SearchAction.ACCEPT.enabled)
        assertFalse(SearchAction.SENT.enabled)
        assertFalse(SearchAction.FRIEND.enabled)
    }

    @Test
    fun relationAfter_updatesOnlyActionableStates() {
        assertEquals(Relation.REQUEST_SENT, FriendsLogic.relationAfter(SearchAction.ADD, Relation.NONE))
        assertEquals(Relation.FRIEND, FriendsLogic.relationAfter(SearchAction.ACCEPT, Relation.REQUEST_RECEIVED))
        assertEquals(Relation.FRIEND, FriendsLogic.relationAfter(SearchAction.FRIEND, Relation.FRIEND))
        assertEquals(Relation.REQUEST_SENT, FriendsLogic.relationAfter(SearchAction.SENT, Relation.REQUEST_SENT))
    }

    @Test
    fun isRecentActivity_isTrueOnlyUnderOneDay() {
        val now = 10L * 24 * 60 * 60 * 1000
        assertTrue(FriendsLogic.isRecentActivity(now, now - 5 * 60 * 1000))
        assertFalse(FriendsLogic.isRecentActivity(now, now - 24L * 60 * 60 * 1000))
        assertFalse(FriendsLogic.isRecentActivity(now, null))
    }

    @Test
    fun initialOf_usesDisplayNameThenUsername() {
        assertEquals("É", FriendsLogic.initialOf("émile", "emile"))
        assertEquals("K", FriendsLogic.initialOf("  ", "karim.r8"))
        assertEquals("", FriendsLogic.initialOf("", ""))
    }
}

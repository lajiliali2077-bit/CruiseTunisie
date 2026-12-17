package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FriendSortingTest {

    private fun item(uid: String, name: String, username: String = uid, last: Long? = null) =
        FriendItem(uid = uid, displayName = name, username = username, avatarUrl = null, lastActiveAt = last)

    private val sami = item("u1", "Sami", "sami_gti", last = 1_000)
    private val emile = item("u2", "Émile", "emile.m3", last = 5_000)
    private val aziz = item("u3", "aziz", "aziz_golf", last = null)
    private val zied = item("u4", "Zied", "zied_r", last = 5_000)
    private val all = listOf(sami, emile, aziz, zied)

    @Test fun alphabeticalIgnoresCaseAndAccents() {
        val sorted = FriendSorting.sort(all, FriendSort.ALPHABETICAL)
        assertEquals(listOf("u3", "u2", "u1", "u4"), sorted.map { it.uid })
    }

    @Test fun recentActivityMostRecentFirstThenNameNullsLast() {
        val sorted = FriendSorting.sort(all, FriendSort.RECENT_ACTIVITY)
        // Émile and Zied tie on 5000 -> by name; Sami next; aziz (unknown) last.
        assertEquals(listOf("u2", "u4", "u1", "u3"), sorted.map { it.uid })
    }

    @Test fun recentActivityAllNullFallsBackToName() {
        val list = listOf(item("a", "Zara"), item("b", "Ali"))
        assertEquals(listOf("b", "a"), FriendSorting.sort(list, FriendSort.RECENT_ACTIVITY).map { it.uid })
    }

    @Test fun sortEmptyList() {
        assertEquals(emptyList<FriendItem>(), FriendSorting.sort(emptyList(), FriendSort.ALPHABETICAL))
    }

    @Test fun filterMatchesDisplayNameWithoutAccents() {
        assertEquals(listOf(emile), FriendSorting.filter(all, "emi"))
        assertEquals(listOf(emile), FriendSorting.filter(all, "ÉMILE"))
    }

    @Test fun filterMatchesUsernameAndAtPrefix() {
        assertEquals(listOf(aziz), FriendSorting.filter(all, "golf"))
        assertEquals(listOf(zied), FriendSorting.filter(all, "@zied_r"))
    }

    @Test fun blankQueryKeepsEverything() {
        assertEquals(all, FriendSorting.filter(all, "   "))
    }

    @Test fun noMatchGivesEmpty() {
        assertEquals(emptyList<FriendItem>(), FriendSorting.filter(all, "porsche"))
    }

    @Test fun normalizeRemovesAccentsAndCase() {
        assertEquals("hedi ecole", FriendSorting.normalize("Hédi École"))
    }
}

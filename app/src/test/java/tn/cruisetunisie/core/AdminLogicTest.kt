package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.ReportEntity
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.local.entities.Visibility

class AdminLogicTest {

    private fun user(
        uid: String,
        name: String,
        username: String = uid,
        email: String = "$uid@mail.tn",
        role: Role = Role.MEMBER,
        banned: Boolean = false,
        createdAt: Long = 0,
    ) = UserEntity(
        uid = uid, username = username, displayName = name, email = email, role = role, banned = banned,
        createdAt = createdAt, updatedAt = createdAt,
    )

    private fun report(id: String, status: String = "OPEN", createdAt: Long = 0) = ReportEntity(
        id = id, targetType = "POST", targetId = "p", reporterId = "r", reason = "Spam", status = status,
        createdAt = createdAt, updatedAt = createdAt,
    )

    private fun event(
        id: String,
        startAt: Long,
        status: EventStatus = EventStatus.PLANNED,
        hidden: Boolean = false,
        updatedAt: Long = 0,
    ) = EventEntity(
        id = id, type = EventType.CAR_MEET, title = id, description = "", organizerId = "o", organizerName = "O",
        visibility = Visibility.PUBLIC, startAt = startAt, meetingLat = 36.8, meetingLng = 10.1, meetingLabel = "Tunis",
        capacity = 10, status = status, hidden = hidden, updatedAt = updatedAt,
    )

    private fun post(id: String, hidden: Boolean = false, pinned: Boolean = false, createdAt: Long = 0, updatedAt: Long = 0) =
        PostEntity(
            id = id, authorId = "a", authorName = "A", text = "t", hidden = hidden, pinned = pinned,
            createdAt = createdAt, updatedAt = updatedAt,
        )

    private val emile = user("u1", "Émile Trabelsi", "emile.m3", createdAt = 300)
    private val aziz = user("u2", "aziz", "aziz_golf", banned = true, createdAt = 100)
    private val admin = user("u3", "Admin Cruise", "admin", email = "admin@cruise.tn", role = Role.ADMIN, createdAt = 200)
    private val zied = user("u4", "Zied", "zied_r", email = "zied@gmail.com", createdAt = 400)
    private val all = listOf(zied, emile, aziz, admin)

    // ---------------------------------------------------------------- filterUsers

    @Test fun nameSortUsesFrenchCollationIgnoringCaseAndAccents() {
        val sorted = AdminLogic.filterUsers(all, "", UserFilter.ALL, UserSort.NAME)
        assertEquals(listOf("u3", "u2", "u1", "u4"), sorted.map { it.uid })
    }

    @Test fun newestSortPutsLatestAccountsFirst() {
        val sorted = AdminLogic.filterUsers(all, "", UserFilter.ALL, UserSort.NEWEST)
        assertEquals(listOf("u4", "u1", "u3", "u2"), sorted.map { it.uid })
    }

    @Test fun queryIgnoresAccentsAndCase() {
        assertEquals(listOf("u1"), AdminLogic.filterUsers(all, "EMILE", UserFilter.ALL, UserSort.NAME).map { it.uid })
        assertEquals(listOf("u1"), AdminLogic.filterUsers(all, "trabèlsi", UserFilter.ALL, UserSort.NAME).map { it.uid })
    }

    @Test fun queryMatchesUsernameWithOrWithoutAtAndEmail() {
        assertEquals(listOf("u2"), AdminLogic.filterUsers(all, "@aziz_g", UserFilter.ALL, UserSort.NAME).map { it.uid })
        assertEquals(listOf("u4"), AdminLogic.filterUsers(all, "gmail", UserFilter.ALL, UserSort.NAME).map { it.uid })
    }

    @Test fun bannedAndAdminFilters() {
        assertEquals(listOf("u2"), AdminLogic.filterUsers(all, "", UserFilter.BANNED, UserSort.NAME).map { it.uid })
        assertEquals(listOf("u3"), AdminLogic.filterUsers(all, "", UserFilter.ADMINS, UserSort.NAME).map { it.uid })
        assertTrue(AdminLogic.filterUsers(all, "zied", UserFilter.BANNED, UserSort.NAME).isEmpty())
    }

    // ---------------------------------------------------------------- openReports

    @Test fun openReportsKeepsOpenOnlyOldestFirst() {
        val list = listOf(
            report("a", createdAt = 30), report("b", "RESOLVED", 10), report("c", createdAt = 10),
            report("d", "DISMISSED", 5), report("e", "open", 20),
        )
        assertEquals(listOf("c", "e", "a"), AdminLogic.openReports(list).map { it.id })
    }

    // ---------------------------------------------------------------- countUpcoming

    @Test fun countUpcomingSkipsPastCancelledAndDone() {
        val now = 1_000L
        val events = listOf(
            event("future", 2_000),
            event("now", now),
            event("past", 500),
            event("cancelled", 3_000, EventStatus.CANCELLED),
            event("done", 3_000, EventStatus.DONE),
            event("hiddenFuture", 4_000, hidden = true),
        )
        assertEquals(3, AdminLogic.countUpcoming(events, now))
        assertEquals(0, AdminLogic.countUpcoming(emptyList(), now))
    }

    // ---------------------------------------------------------------- canBan

    @Test fun onlyAdminMayBanAMemberButNotSelfOrAnotherAdmin() {
        assertTrue(AdminLogic.canBan(Role.ADMIN, zied, actorUid = "u3"))
        assertFalse(AdminLogic.canBan(Role.MEMBER, zied, actorUid = "u1"))
        assertFalse(AdminLogic.canBan(Role.ADMIN, admin, actorUid = "u3"))
        val otherAdmin = user("u9", "Autre admin", role = Role.ADMIN)
        assertFalse(AdminLogic.canBan(Role.ADMIN, otherAdmin, actorUid = "u3"))
        assertTrue(AdminLogic.canBan(Role.ADMIN, aziz, actorUid = "u3")) // un-ban uses the same rule
    }

    // ---------------------------------------------------------------- helpers

    @Test fun targetOfParsesAnyCase() {
        assertEquals(ReportTarget.POST, AdminLogic.targetOf("post"))
        assertEquals(ReportTarget.COMMENT, AdminLogic.targetOf(" COMMENT "))
        assertEquals(ReportTarget.EVENT, AdminLogic.targetOf("Event"))
        assertEquals(ReportTarget.USER, AdminLogic.targetOf("USER"))
        assertEquals(ReportTarget.UNKNOWN, AdminLogic.targetOf("group"))
        assertEquals(ReportTarget.UNKNOWN, AdminLogic.targetOf("unknown"))
    }

    @Test fun moderationContentSplitsHiddenAndPinned() {
        val posts = listOf(
            post("visible"),
            post("hiddenOld", hidden = true, updatedAt = 1),
            post("hiddenNew", hidden = true, updatedAt = 5),
            post("pinned", pinned = true, createdAt = 3),
            post("pinnedHidden", hidden = true, pinned = true, updatedAt = 2),
        )
        val events = listOf(event("e1", 0), event("e2", 0, hidden = true))
        val content = AdminLogic.moderationContent(posts, events)
        assertEquals(listOf("hiddenNew", "pinnedHidden", "hiddenOld"), content.hiddenPosts.map { it.id })
        assertEquals(listOf("pinned"), content.pinnedPosts.map { it.id })
        assertEquals(listOf("e2"), content.hiddenEvents.map { it.id })
        assertFalse(content.isEmpty)
        assertTrue(AdminLogic.moderationContent(emptyList(), emptyList()).isEmpty)
    }

    @Test fun readoutDigitsPadsWithGhostZeros() {
        assertEquals("00" to "7", AdminLogic.readoutDigits(7))
        assertEquals("" to "128", AdminLogic.readoutDigits(128))
        assertEquals("" to "1024", AdminLogic.readoutDigits(1024))
        assertEquals("00" to "0", AdminLogic.readoutDigits(-3))
    }
}

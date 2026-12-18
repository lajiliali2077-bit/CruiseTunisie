package tn.cruisetunisie.ui.forum.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.Role

class PostDetailLogicTest {

    private fun post(authorId: String = "author", pinned: Boolean = false, hidden: Boolean = false) = PostEntity(
        id = "p1", authorId = authorId, authorName = "Auteur", text = "Salut #sortie",
        pinned = pinned, hidden = hidden, createdAt = 1L, updatedAt = 1L,
    )

    private fun comment(authorId: String) = CommentEntity(
        id = "c1", postId = "p1", authorId = authorId, authorName = "Sarra", text = "Top", createdAt = 1L, updatedAt = 1L,
    )

    @Test
    fun member_onOthersPost_canOnlyReport() {
        val a = PostDetailLogic.postActions(post(), "me", Role.MEMBER, banned = false)
        assertTrue(a.canReport)
        assertFalse(a.canDelete)
        assertFalse(a.canPin || a.canUnpin || a.canHide || a.canShow)
    }

    @Test
    fun author_canDeleteOwnPost_butNotReportIt() {
        val a = PostDetailLogic.postActions(post(authorId = "me"), "me", Role.MEMBER, banned = false)
        assertTrue(a.canDelete)
        assertFalse(a.canReport)
    }

    @Test
    fun bannedAuthor_cannotDeleteOrReport() {
        val own = PostDetailLogic.postActions(post(authorId = "me"), "me", Role.MEMBER, banned = true)
        val other = PostDetailLogic.postActions(post(), "me", Role.MEMBER, banned = true)
        assertFalse(own.canDelete)
        assertFalse(other.canReport)
    }

    @Test
    fun admin_getsPinOrUnpin_andHideOrShow_fromCurrentState() {
        val plain = PostDetailLogic.postActions(post(), "admin", Role.ADMIN, banned = false)
        assertTrue(plain.canPin && plain.canHide && plain.canDelete)
        assertFalse(plain.canUnpin || plain.canShow)

        val moderated = PostDetailLogic.postActions(post(pinned = true, hidden = true), "admin", Role.ADMIN, banned = false)
        assertTrue(moderated.canUnpin && moderated.canShow)
        assertFalse(moderated.canPin || moderated.canHide)
    }

    @Test
    fun noSessionOrNoPost_noActions() {
        assertEquals(PostDetailLogic.PostActions(), PostDetailLogic.postActions(null, "me", Role.MEMBER, false))
        assertEquals(PostDetailLogic.PostActions(), PostDetailLogic.postActions(post(), null, null, false))
    }

    @Test
    fun commentActions_reportOthers_deleteMine_adminDeletesAny() {
        val others = PostDetailLogic.commentActions(comment("someone"), "me", Role.MEMBER, banned = false)
        assertTrue(others.canReport)
        assertFalse(others.canDelete)

        val mine = PostDetailLogic.commentActions(comment("me"), "me", Role.MEMBER, banned = false)
        assertTrue(mine.canDelete)
        assertFalse(mine.canReport)

        val asAdmin = PostDetailLogic.commentActions(comment("someone"), "admin", Role.ADMIN, banned = false)
        assertTrue(asAdmin.canDelete)

        val banned = PostDetailLogic.commentActions(comment("me"), "me", Role.MEMBER, banned = true)
        assertFalse(banned.hasAny)
    }

    @Test
    fun initialOf_takesFirstLetterUppercase() {
        assertEquals("Y", PostDetailLogic.initialOf("  yassine"))
        assertEquals("É", PostDetailLogic.initialOf("élodie"))
        assertEquals("", PostDetailLogic.initialOf("   "))
    }
}

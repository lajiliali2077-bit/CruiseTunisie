package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.PostEntity

class ForumLogicTest {

    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    private fun post(
        id: String,
        hoursAgo: Long,
        text: String = "Texte $id",
        author: String = "u1",
        authorName: String = "Sami",
        tags: List<String> = emptyList(),
        likes: Int = 0,
        comments: Int = 0,
        pinned: Boolean = false,
        hidden: Boolean = false,
    ) = PostEntity(
        id = id,
        authorId = author,
        authorName = authorName,
        text = text,
        tags = tags,
        likeCount = likes,
        commentCount = comments,
        pinned = pinned,
        hidden = hidden,
        createdAt = now - hoursAgo * hour,
        updatedAt = now - hoursAgo * hour,
    )

    // ---------------------------------------------------------------- tags

    @Test
    fun extractTags_keepsOnlyForumTags_lowercaseDistinctInOrder() {
        val tags = ForumLogic.extractTags("Grosse #Sortie ce soir #photo #random #sortie #CarMeet")
        assertEquals(listOf("sortie", "photo", "carmeet"), tags)
    }

    @Test
    fun extractTags_preservesAccent_andAcceptsTagWrittenWithoutAccent() {
        assertEquals(listOf("mécanique"), ForumLogic.extractTags("Souci moteur #mécanique"))
        assertEquals(listOf("mécanique"), ForumLogic.extractTags("Souci moteur #Mecanique"))
    }

    @Test
    fun extractTags_noTag_returnsEmpty() {
        assertTrue(ForumLogic.extractTags("Pas de hashtag ici, juste un # isolé").isEmpty())
    }

    @Test
    fun normalizeTag_stripsHash_andRejectsUnknown() {
        assertEquals("annonce", ForumLogic.normalizeTag("#Annonce"))
        assertEquals("mécanique", ForumLogic.normalizeTag("mecanique"))
        assertNull(ForumLogic.normalizeTag("#voyage"))
        assertNull(ForumLogic.normalizeTag("#"))
    }

    // ---------------------------------------------------------------- visibility

    @Test
    fun apply_hiddenPost_visibleOnlyToAdminAndAuthor() {
        val posts = listOf(post("a", 1), post("h", 2, author = "u2", hidden = true))
        assertEquals(listOf("a"), ForumLogic.apply(posts, FeedQuery(), isAdmin = false, myUid = "u1").map { it.id })
        assertEquals(listOf("a", "h"), ForumLogic.apply(posts, FeedQuery(), isAdmin = false, myUid = "u2").map { it.id })
        assertEquals(listOf("a", "h"), ForumLogic.apply(posts, FeedQuery(), isAdmin = true, myUid = "u1").map { it.id })
        assertEquals(listOf("a"), ForumLogic.apply(posts, FeedQuery(), isAdmin = false, myUid = null).map { it.id })
    }

    // ---------------------------------------------------------------- sort

    @Test
    fun apply_recent_pinnedFirstThenNewest() {
        val posts = listOf(post("old", 10), post("new", 1), post("pin", 50, pinned = true))
        val ids = ForumLogic.apply(posts, FeedQuery(sort = PostSort.RECENT), false, "u1").map { it.id }
        assertEquals(listOf("pin", "new", "old"), ids)
    }

    @Test
    fun apply_popular_scoreIsTwoLikesPlusComments_tieBrokenByRecent() {
        val posts = listOf(
            post("likes", 5, likes = 5, comments = 0), // 10
            post("comments", 4, likes = 1, comments = 9), // 11
            post("tieOld", 8, likes = 2, comments = 1), // 5
            post("tieNew", 2, likes = 1, comments = 3), // 5
            post("pin", 1, pinned = true),
        )
        val ids = ForumLogic.apply(posts, FeedQuery(sort = PostSort.POPULAR), false, "u1").map { it.id }
        assertEquals(listOf("pin", "comments", "likes", "tieNew", "tieOld"), ids)
    }

    // ---------------------------------------------------------------- filter and search

    @Test
    fun apply_tagFilter_matchesTagsStoredWithOrWithoutHash() {
        val posts = listOf(
            post("a", 1, tags = listOf("#mécanique", "#sortie")),
            post("b", 2, tags = listOf("sortie")),
            post("c", 3, tags = listOf("photo")),
        )
        val sortie = ForumLogic.apply(posts, FeedQuery(tag = "sortie"), false, "u1").map { it.id }
        assertEquals(listOf("a", "b"), sortie)
        val meca = ForumLogic.apply(posts, FeedQuery(tag = "#mécanique"), false, "u1").map { it.id }
        assertEquals(listOf("a"), meca)
    }

    @Test
    fun apply_search_isAccentAndCaseInsensitive_onTextAuthorAndTags() {
        val posts = listOf(
            post("text", 1, text = "Meet à Sidi Bou Saïd ce soir"),
            post("author", 2, authorName = "Hédi"),
            post("tag", 3, tags = listOf("#mécanique")),
            post("none", 4, text = "Rien à voir"),
        )
        fun search(q: String) = ForumLogic.apply(posts, FeedQuery(text = q), false, "u1").map { it.id }
        assertEquals(listOf("text"), search("SAID"))
        assertEquals(listOf("author"), search("hedi"))
        assertEquals(listOf("tag"), search("#mecanique"))
        assertEquals(4, search("  ").size)
    }

    @Test
    fun apply_searchAndTagCombine() {
        val posts = listOf(
            post("a", 1, text = "Sortie Zaghouan", tags = listOf("sortie")),
            post("b", 2, text = "Sortie Cap Bon", tags = listOf("sortie")),
            post("c", 3, text = "Zaghouan photos", tags = listOf("photo")),
        )
        val ids = ForumLogic.apply(posts, FeedQuery(text = "zaghouan", tag = "sortie"), false, "u1").map { it.id }
        assertEquals(listOf("a"), ids)
    }

    // ---------------------------------------------------------------- validation

    @Test
    fun validatePost_emptyWithoutMedia_isError_butMediaAloneIsFine() {
        assertEquals(PostError.EMPTY, ForumLogic.validatePost("   ", hasMedia = false))
        assertNull(ForumLogic.validatePost("", hasMedia = true))
        assertNull(ForumLogic.validatePost("Salut", hasMedia = false))
    }

    @Test
    fun validatePost_tooLong() {
        assertNull(ForumLogic.validatePost("a".repeat(ForumLogic.TEXT_MAX), false))
        assertEquals(PostError.TOO_LONG, ForumLogic.validatePost("a".repeat(ForumLogic.TEXT_MAX + 1), true))
    }

    @Test
    fun validateComment_emptyAndTooLong() {
        assertEquals(PostError.EMPTY, ForumLogic.validateComment(" "))
        assertNull(ForumLogic.validateComment("b".repeat(ForumLogic.COMMENT_MAX)))
        assertEquals(PostError.TOO_LONG, ForumLogic.validateComment("b".repeat(ForumLogic.COMMENT_MAX + 1)))
    }

    @Test
    fun popularity_likeWeighsTwice() {
        assertEquals(7, ForumLogic.popularity(post("p", 1, likes = 3, comments = 1)))
        assertFalse(ForumLogic.isVisible(post("h", 1, author = "u2", hidden = true), false, "u1"))
    }
}

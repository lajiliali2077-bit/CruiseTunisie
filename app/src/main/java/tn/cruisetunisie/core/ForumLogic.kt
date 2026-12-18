package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.PostEntity
import java.text.Normalizer
import java.util.Locale

/** The five forum tags of SPEC §5.6, stored without the leading '#'. */
val FORUM_TAGS: List<String> = listOf("sortie", "carmeet", "photo", "mécanique", "annonce")

/** Feed order: newest first, or most liked/commented first. */
enum class PostSort { RECENT, POPULAR }

/** What the user asked the feed to show: search text, one tag (null = all) and the sort. */
data class FeedQuery(
    val text: String = "",
    val tag: String? = null,
    val sort: PostSort = PostSort.RECENT,
)

/** Why a post or a comment cannot be published. */
enum class PostError { EMPTY, TOO_LONG }

/**
 * Forum business rules (SPEC §5.6), pure Kotlin so they are tested on the JVM:
 * tag parsing, visibility of hidden posts, pinned-first sorting, search and validation.
 */
object ForumLogic {

    const val TEXT_MAX = 1000
    const val COMMENT_MAX = 500

    /** Weight of a like compared to a comment in the "popular" score. */
    private const val LIKE_WEIGHT = 2

    private val TAG_REGEX = Regex("#([\\p{L}\\p{N}_]+)")
    private val MARKS_REGEX = Regex("\\p{Mn}+")

    /** Lowercase, without accents: « Mécanique » -> « mecanique ». Used for every comparison. */
    fun fold(s: String): String =
        MARKS_REGEX.replace(Normalizer.normalize(s.trim().lowercase(Locale.FRANCE), Normalizer.Form.NFD), "")

    /**
     * Canonical form of a tag: « #Mecanique », « mécanique » and « #mécanique » all give « mécanique ».
     * Returns null for a tag that is not one of [FORUM_TAGS]. (The demo seed stores tags with a '#'.)
     */
    fun normalizeTag(tag: String): String? {
        val folded = fold(tag.trim().removePrefix("#"))
        if (folded.isEmpty()) return null
        return FORUM_TAGS.firstOrNull { fold(it) == folded }
    }

    /** The forum tags written as #tag in [text], in order of appearance, without duplicates. */
    fun extractTags(text: String): List<String> =
        TAG_REGEX.findAll(text).mapNotNull { normalizeTag(it.groupValues[1]) }.distinct().toList()

    /** Tags of [post] in canonical form (unknown tags dropped). */
    fun tagsOf(post: PostEntity): List<String> = post.tags.mapNotNull { normalizeTag(it) }.distinct()

    /** Score used by [PostSort.POPULAR]: a like counts twice as much as a comment. */
    fun popularity(post: PostEntity): Int = post.likeCount * LIKE_WEIGHT + post.commentCount

    /** A hidden post is only shown to the admin and to its author. */
    fun isVisible(post: PostEntity, isAdmin: Boolean, myUid: String?): Boolean =
        !post.hidden || isAdmin || (myUid != null && post.authorId == myUid)

    /** True when [post] contains the search [text] (accent- and case-insensitive) in its text, author or tags. */
    fun matches(post: PostEntity, text: String): Boolean {
        val needle = fold(text.trim().removePrefix("#"))
        if (needle.isEmpty()) return true
        return fold(post.text).contains(needle) ||
            fold(post.authorName).contains(needle) ||
            tagsOf(post).any { fold(it).contains(needle) }
    }

    /** Visibility, search, tag filter, then pinned first and the chosen sort. */
    fun apply(posts: List<PostEntity>, q: FeedQuery, isAdmin: Boolean, myUid: String?): List<PostEntity> {
        val tag = q.tag?.let { normalizeTag(it) }
        val filtered = posts.filter { post ->
            isVisible(post, isAdmin, myUid) &&
                matches(post, q.text) &&
                (tag == null || tag in tagsOf(post))
        }
        val order = when (q.sort) {
            PostSort.RECENT -> compareByDescending<PostEntity> { it.pinned }
                .thenByDescending { it.createdAt }
            PostSort.POPULAR -> compareByDescending<PostEntity> { it.pinned }
                .thenByDescending { popularity(it) }
                .thenByDescending { it.createdAt }
        }
        return filtered.sortedWith(order.thenBy { it.id })
    }

    /** A post needs some text or a media; the text is limited to [TEXT_MAX] characters. */
    fun validatePost(text: String, hasMedia: Boolean): PostError? {
        val clean = text.trim()
        return when {
            clean.isEmpty() && !hasMedia -> PostError.EMPTY
            clean.length > TEXT_MAX -> PostError.TOO_LONG
            else -> null
        }
    }

    /** A comment needs text, at most [COMMENT_MAX] characters. */
    fun validateComment(text: String): PostError? {
        val clean = text.trim()
        return when {
            clean.isEmpty() -> PostError.EMPTY
            clean.length > COMMENT_MAX -> PostError.TOO_LONG
            else -> null
        }
    }
}

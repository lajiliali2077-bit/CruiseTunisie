package tn.cruisetunisie.ui.friends

import tn.cruisetunisie.data.repo.Relation
import java.util.Locale

/** Pure rules of the friends screen (no Android classes: tested on the JVM). */
object FriendsLogic {

    /** Shortest username prefix worth a Firestore query. */
    const val MIN_QUERY_LENGTH = 2

    /** Debounce of the username search field, in milliseconds. */
    const val SEARCH_DEBOUNCE_MS = 300L

    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** "  @Yassine " -> "yassine" (usernames are stored lowercase). */
    fun normalizeQuery(raw: String): String =
        raw.trim().removePrefix("@").trim().lowercase(Locale.ROOT)

    fun isSearchable(normalized: String): Boolean = normalized.length >= MIN_QUERY_LENGTH

    /** Button shown next to a search result, from the link between me and that user. */
    enum class SearchAction(val enabled: Boolean) {
        ADD(true),
        SENT(false),
        ACCEPT(true),
        FRIEND(false),
    }

    fun actionFor(relation: Relation): SearchAction = when (relation) {
        Relation.NONE -> SearchAction.ADD
        Relation.REQUEST_SENT -> SearchAction.SENT
        Relation.REQUEST_RECEIVED -> SearchAction.ACCEPT
        Relation.FRIEND -> SearchAction.FRIEND
    }

    /** Relation after a successful tap on [action] (optimistic update of the result list). */
    fun relationAfter(action: SearchAction, current: Relation): Relation = when (action) {
        SearchAction.ADD -> Relation.REQUEST_SENT
        SearchAction.ACCEPT -> Relation.FRIEND
        SearchAction.SENT, SearchAction.FRIEND -> current
    }

    /** "Il y a X min" is highlighted in amber only while it is live (less than a day old). */
    fun isRecentActivity(nowMs: Long, lastActiveAt: Long?): Boolean =
        lastActiveAt != null && nowMs - lastActiveAt < DAY_MS

    /** First letter shown in the avatar circle when the user has no photo. */
    fun initialOf(displayName: String, username: String): String {
        val source = displayName.trim().ifEmpty { username.trim() }
        return source.firstOrNull()?.toString()?.uppercase(Locale.FRANCE).orEmpty()
    }
}

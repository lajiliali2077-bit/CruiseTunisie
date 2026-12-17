package tn.cruisetunisie.core

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Order of the friends list (SPEC §5.5). */
enum class FriendSort { RECENT_ACTIVITY, ALPHABETICAL }

/** One row of the friends list; [lastActiveAt] = last known position time, else last profile update. */
data class FriendItem(
    val uid: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String?,
    val lastActiveAt: Long?,
)

/**
 * Pure sorting / filtering of the friends list (no Android classes: tested on the JVM).
 * Names are compared the French way: case and accents ignored (« Émile » next to « emile »).
 */
object FriendSorting {

    fun sort(items: List<FriendItem>, sort: FriendSort): List<FriendItem> {
        val byName = nameComparator()
        val comparator: Comparator<FriendItem> = when (sort) {
            FriendSort.ALPHABETICAL -> byName
            FriendSort.RECENT_ACTIVITY -> Comparator<FriendItem> { a, b ->
                val ta = a.lastActiveAt
                val tb = b.lastActiveAt
                when {
                    ta == null && tb == null -> 0
                    ta == null -> 1 // unknown activity goes last
                    tb == null -> -1
                    else -> tb.compareTo(ta) // most recent first
                }
            }.then(byName)
        }
        return items.sortedWith(comparator)
    }

    /** Keeps the items whose display name or username contains [query] (case and accents ignored). */
    fun filter(items: List<FriendItem>, query: String): List<FriendItem> {
        val q = normalize(query.trim().removePrefix("@"))
        if (q.isEmpty()) return items
        return items.filter { normalize(it.displayName).contains(q) || normalize(it.username).contains(q) }
    }

    /** Lowercase, without diacritics: « Hédi » → « hedi ». */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase(Locale.ROOT)

    private fun nameComparator(): Comparator<FriendItem> {
        val collator = Collator.getInstance(Locale.FRANCE).apply { strength = Collator.PRIMARY }
        return Comparator<FriendItem> { a, b -> collator.compare(a.displayName, b.displayName) }
            .thenBy { it.username }
            .thenBy { it.uid }
    }

    private val DIACRITICS = Regex("\\p{Mn}+")
}

package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.ReportEntity
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Filter chips of the admin member list. */
enum class UserFilter { ALL, BANNED, ADMINS }

/** Sort of the admin member list: alphabetical (French collation) or newest accounts first. */
enum class UserSort { NAME, NEWEST }

/** Kind of content a moderation report points to (ReportEntity.targetType, stored in upper case). */
enum class ReportTarget { POST, COMMENT, USER, EVENT, UNKNOWN }

/** Content the admin can restore from the « Contenus » tab. */
data class ModerationContent(
    val hiddenPosts: List<PostEntity>,
    val pinnedPosts: List<PostEntity>,
    val hiddenEvents: List<EventEntity>,
) {
    val isEmpty: Boolean get() = hiddenPosts.isEmpty() && pinnedPosts.isEmpty() && hiddenEvents.isEmpty()
}

/**
 * Pure rules of the administration screen (SPEC §5.7), tested on the JVM: member search/filter/sort,
 * report queue, dashboard counters and who may be banned.
 */
object AdminLogic {

    const val STATUS_OPEN = "OPEN"
    const val STATUS_RESOLVED = "RESOLVED"
    const val STATUS_DISMISSED = "DISMISSED"

    private val MARKS = "\\p{M}+".toRegex()

    /**
     * Members matching [query] (case and accent insensitive, on display name, username and e-mail), restricted by
     * [filter], sorted by [sort]. Ties are broken by uid so the order is stable.
     */
    fun filterUsers(users: List<UserEntity>, query: String, filter: UserFilter, sort: UserSort): List<UserEntity> {
        val q = normalize(query.trim().removePrefix("@"))
        val matching = users.filter { user ->
            val keep = when (filter) {
                UserFilter.ALL -> true
                UserFilter.BANNED -> user.banned
                UserFilter.ADMINS -> user.role == Role.ADMIN
            }
            keep && (q.isEmpty() || listOf(user.displayName, user.username, user.email).any { normalize(it).contains(q) })
        }
        return when (sort) {
            UserSort.NAME -> {
                val collator = Collator.getInstance(Locale.FRANCE).apply { strength = Collator.PRIMARY }
                matching.sortedWith(
                    compareBy<UserEntity, String>(collator) { it.displayName.ifBlank { it.username } }.thenBy { it.uid },
                )
            }
            UserSort.NEWEST -> matching.sortedWith(compareByDescending<UserEntity> { it.createdAt }.thenBy { it.uid })
        }
    }

    /** The moderation queue: OPEN reports only, oldest first (first come, first served). */
    fun openReports(reports: List<ReportEntity>): List<ReportEntity> =
        reports.filter { it.status.equals(STATUS_OPEN, ignoreCase = true) }
            .sortedWith(compareBy<ReportEntity> { it.createdAt }.thenBy { it.id })

    /** Events still to come: neither cancelled nor done, and starting now or later (hidden ones are counted too). */
    fun countUpcoming(events: List<EventEntity>, nowMs: Long): Int =
        events.count { it.status != EventStatus.CANCELLED && it.status != EventStatus.DONE && it.startAt >= nowMs }

    /** Only an admin may ban, never themselves and never another admin (the rules also forbid touching roles). */
    fun canBan(actorRole: Role, target: UserEntity, actorUid: String): Boolean =
        RolePolicy.canAccessAdmin(actorRole) && target.uid != actorUid && target.role != Role.ADMIN

    /** Parses ReportEntity.targetType ("post", "POST", ...) into a [ReportTarget]. */
    fun targetOf(targetType: String): ReportTarget =
        ReportTarget.entries.firstOrNull { it != ReportTarget.UNKNOWN && it.name.equals(targetType.trim(), true) }
            ?: ReportTarget.UNKNOWN

    /** « Contenus » tab: hidden posts and hidden events (newest first), pinned visible posts. */
    fun moderationContent(posts: List<PostEntity>, events: List<EventEntity>): ModerationContent = ModerationContent(
        hiddenPosts = posts.filter { it.hidden }.sortedByDescending { it.updatedAt },
        pinnedPosts = posts.filter { it.pinned && !it.hidden }.sortedByDescending { it.createdAt },
        hiddenEvents = events.filter { it.hidden }.sortedByDescending { it.updatedAt },
    )

    /** Splits a counter into ghost leading zeros and significant digits for the 3-digit readout ("007" -> "00", "7"). */
    fun readoutDigits(value: Int, width: Int = 3): Pair<String, String> {
        val digits = value.coerceAtLeast(0).toString()
        val pad = (width - digits.length).coerceAtLeast(0)
        return "0".repeat(pad) to digits
    }

    private fun normalize(text: String): String =
        MARKS.replace(Normalizer.normalize(text.lowercase(Locale.FRANCE), Normalizer.Form.NFD), "")
}

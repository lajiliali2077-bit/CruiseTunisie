package tn.cruisetunisie.ui.map

import tn.cruisetunisie.core.EventFilter
import tn.cruisetunisie.core.EventListItem
import tn.cruisetunisie.core.EventQuery
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.FriendLocationEntity

/** A person shown on the map: a friend (red ring) or a co-member of one of my groups (blue ring). */
data class PersonPin(
    val location: FriendLocationEntity,
    val isFriend: Boolean,
    val stale: Boolean,
)

/** Pure map rules (SPEC §5.4), kept out of the Fragment so they run in JVM unit tests. */
object MapLogic {

    /** A position older than this is drawn dimmed ("position ancienne"). */
    const val STALE_MS: Long = 30L * 60 * 1000

    /** Radius slider bounds (km). */
    const val MIN_RADIUS_KM = 5
    const val MAX_RADIUS_KM = 200
    const val RADIUS_STEP_KM = 5

    /** Below this speed the person is considered parked: no "Roule à X km/h" line. */
    const val MOVING_KMH = 3.0

    fun isStale(updatedAt: Long, nowMs: Long): Boolean = nowMs - updatedAt > STALE_MS

    /**
     * Visible people, my own row excluded. Fresh positions first, then most recent first, so the
     * dimmed (stale) markers are drawn under the live ones.
     */
    fun pins(
        locations: List<FriendLocationEntity>,
        friendUids: Set<String>,
        myUid: String?,
        nowMs: Long,
    ): List<PersonPin> = locations
        .asSequence()
        .filter { it.uid != myUid }
        .map { PersonPin(it, isFriend = it.uid in friendUids, stale = isStale(it.updatedAt, nowMs)) }
        .sortedWith(compareBy<PersonPin> { it.stale }.thenByDescending { it.location.updatedAt })
        .toList()

    /** Upcoming / ongoing events within [radiusKm] of [me] (all of them when my position is unknown). */
    fun nearbyEvents(
        events: List<EventEntity>,
        me: LatLng?,
        radiusKm: Int,
        myUid: String?,
        myGroupIds: Set<String>,
        isAdmin: Boolean,
        nowMs: Long,
    ): List<EventListItem> = EventFilter.apply(
        events = events,
        query = EventQuery(radiusKm = radiusKm),
        me = me,
        myUid = myUid,
        myGroupIds = myGroupIds,
        isAdmin = isAdmin,
        nowMs = nowMs,
    )

    /** Snaps a slider value to the allowed radius range and step. */
    fun clampRadius(km: Int): Int {
        val clamped = km.coerceIn(MIN_RADIUS_KM, MAX_RADIUS_KM)
        return (clamped / RADIUS_STEP_KM) * RADIUS_STEP_KM
    }

    /** Speed in whole km/h when the person is actually moving, else null. */
    fun displaySpeed(speedKmh: Double?): Int? =
        speedKmh?.takeIf { it >= MOVING_KMH }?.let { Math.round(it).toInt() }

    /** One uppercase letter for the avatar monogram ("?" when the name is blank). */
    fun monogram(name: String): String =
        name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
}

package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventType

/** One stop of a sortie: a waypoint or the final destination. */
data class Stop(val label: String, val point: LatLng)

/**
 * Progress of an ongoing sortie (SPEC §5.3): a stop counts as reached once my position comes within
 * [REACHED_METERS] of it. A reached stop stays reached (the set only grows), so GPS jitter cannot undo it.
 * Plain Kotlin, tested on the JVM.
 */
object SortieProgress {

    const val REACHED_METERS = 300.0

    /** Waypoints in their order, then the destination. A CAR_MEET has no route, so no stops. */
    fun stopsOf(event: EventEntity): List<Stop> {
        if (event.type == EventType.CAR_MEET) return emptyList()
        val stops = event.waypoints.map { Stop(it.label, LatLng(it.lat, it.lng)) }.toMutableList()
        val lat = event.destLat
        val lng = event.destLng
        if (lat != null && lng != null) stops += Stop(event.destLabel.orEmpty(), LatLng(lat, lng))
        return stops
    }

    /** [reached] plus the index of every stop within [REACHED_METERS] of [position]. */
    fun update(reached: Set<Int>, stops: List<Stop>, position: LatLng): Set<Int> {
        val now = stops.indices.filter { GeoUtils.isWithin(position, stops[it].point, REACHED_METERS) }
        return if (now.all { it in reached }) reached else reached + now
    }

    /** Stops reached by the last update (in stop order), used for the "étape atteinte" notification. */
    fun newlyReached(before: Set<Int>, after: Set<Int>): List<Int> = (after - before).sorted()

    /** Share of stops reached, between 0 and 1 (0 when there is no stop). */
    fun fraction(reached: Set<Int>, total: Int): Float {
        if (total <= 0) return 0f
        val count = reached.count { it in 0 until total }
        return count.toFloat() / total
    }
}

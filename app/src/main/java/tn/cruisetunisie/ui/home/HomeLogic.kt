package tn.cruisetunisie.ui.home

import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.EventPeriod
import tn.cruisetunisie.core.EventQuery
import tn.cruisetunisie.core.VisibilityFilter
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.ui.settings.DistanceFormat

/** Pure helpers of the Home screen (tested on the JVM): filter badge, distance text, greeting name. */
object HomeLogic {

    /** Number of filters that differ from the defaults (text search and sort are not counted). */
    fun activeFilterCount(q: EventQuery): Int {
        var n = 0
        if (q.types != EventType.entries.toSet()) n++
        if (q.visibility != VisibilityFilter.ALL) n++
        if (q.period != EventPeriod.ALL) n++
        if (q.radiusKm != null) n++
        return n
    }

    /** Same query with every filter back to its default; keeps the text and the sort. */
    fun resetFilters(q: EventQuery): EventQuery = EventQuery(text = q.text, sort = q.sort)

    /** An empty type selection means "every type" (the user unticked both chips). */
    fun normalizeTypes(types: Set<EventType>): Set<EventType> = types.ifEmpty { EventType.entries.toSet() }

    /** Number part of a distance in the chosen unit, French format: 12.46 km -> "12,5"; miles converted. */
    fun distanceNumber(km: Double, units: Units): String = when (units) {
        Units.KM -> DateFormats.formatKm(km)
        Units.MILES -> DateFormats.formatKm(DistanceFormat.kmToMiles(km))
    }

    /** First word of the display name, or null when it is blank. */
    fun firstName(displayName: String?): String? =
        displayName?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotBlank() }

    /** Progress of the capacity bar in percent (0..100), safe for a zero capacity. */
    fun fillPercent(participants: Int, capacity: Int): Int =
        if (capacity <= 0) 0 else ((participants.coerceAtLeast(0) * 100) / capacity).coerceIn(0, 100)
}

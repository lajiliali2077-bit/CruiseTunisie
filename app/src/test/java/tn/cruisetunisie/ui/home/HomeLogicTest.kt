package tn.cruisetunisie.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tn.cruisetunisie.core.EventPeriod
import tn.cruisetunisie.core.EventQuery
import tn.cruisetunisie.core.EventSort
import tn.cruisetunisie.core.VisibilityFilter
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventType

class HomeLogicTest {

    @Test
    fun defaultQuery_hasNoActiveFilter() {
        assertEquals(0, HomeLogic.activeFilterCount(EventQuery()))
    }

    @Test
    fun textAndSort_areNotCountedAsFilters() {
        assertEquals(0, HomeLogic.activeFilterCount(EventQuery(text = "sousse", sort = EventSort.POPULARITY)))
    }

    @Test
    fun eachChangedFilter_countsOnce() {
        val q = EventQuery(
            types = setOf(EventType.SORTIE),
            visibility = VisibilityFilter.MY_GROUPS,
            period = EventPeriod.WEEK,
            radiusKm = 25,
        )
        assertEquals(4, HomeLogic.activeFilterCount(q))
    }

    @Test
    fun resetFilters_keepsTextAndSort() {
        val q = EventQuery(text = "nabeul", sort = EventSort.DISTANCE, period = EventPeriod.TODAY, radiusKm = 10)
        val reset = HomeLogic.resetFilters(q)
        assertEquals(EventQuery(text = "nabeul", sort = EventSort.DISTANCE), reset)
        assertEquals(0, HomeLogic.activeFilterCount(reset))
    }

    @Test
    fun emptyTypeSelection_meansAllTypes() {
        assertEquals(EventType.entries.toSet(), HomeLogic.normalizeTypes(emptySet()))
        assertEquals(setOf(EventType.CAR_MEET), HomeLogic.normalizeTypes(setOf(EventType.CAR_MEET)))
    }

    @Test
    fun distance_usesFrenchDecimalCommaAndUnits() {
        assertEquals("12,5", HomeLogic.distanceNumber(12.46, Units.KM))
        // 16.09344 km = 10 miles
        assertEquals("10", HomeLogic.distanceNumber(16.09344, Units.MILES))
    }

    @Test
    fun firstName_takesFirstWordOrNull() {
        assertEquals("Ali", HomeLogic.firstName("  Ali Ben Salah "))
        assertNull(HomeLogic.firstName("   "))
        assertNull(HomeLogic.firstName(null))
    }

    @Test
    fun fillPercent_isClampedAndSafe() {
        assertEquals(60, HomeLogic.fillPercent(12, 20))
        assertEquals(100, HomeLogic.fillPercent(25, 20))
        assertEquals(0, HomeLogic.fillPercent(3, 0))
    }
}

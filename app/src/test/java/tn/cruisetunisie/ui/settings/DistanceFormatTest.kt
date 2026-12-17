package tn.cruisetunisie.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import tn.cruisetunisie.data.local.Units

class DistanceFormatTest {

    @Test
    fun radiusNumber_inKilometres_isFrenchFormatted() {
        assertEquals("50", DistanceFormat.radiusNumber(50, Units.KM))
    }

    @Test
    fun radiusNumber_inMiles_usesFrenchComma() {
        assertEquals("31,1", DistanceFormat.radiusNumber(50, Units.MILES))
        assertEquals("3,1", DistanceFormat.radiusNumber(5, Units.MILES))
    }

    @Test
    fun snapRadius_clampsAndRoundsToTheSliderGrid() {
        assertEquals(5, DistanceFormat.snapRadius(0))
        assertEquals(200, DistanceFormat.snapRadius(500))
        assertEquals(50, DistanceFormat.snapRadius(50))
        assertEquals(50, DistanceFormat.snapRadius(52))
        assertEquals(55, DistanceFormat.snapRadius(53))
    }
}

package tn.cruisetunisie.ui.events.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class EventIntentsTest {

    @Test fun coordinatesUseDotWhateverTheLocale() {
        assertEquals("google.navigation:q=36.806500,10.181500", EventIntents.navigationUri(36.8065, 10.1815))
        assertEquals("https://waze.com/ul?ll=36.806500,10.181500&navigate=yes", EventIntents.wazeUrl(36.8065, 10.1815))
    }

    @Test fun geoUriEncodesLabel() {
        assertEquals(
            "geo:36.800000,10.200000?q=36.800000,10.200000(Lac%202%20%C3%A0%20Tunis)",
            EventIntents.geoUri(36.8, 10.2, "Lac 2 à Tunis"),
        )
        assertEquals("geo:36.800000,10.200000?q=36.800000,10.200000", EventIntents.geoUri(36.8, 10.2, " "))
    }

    @Test fun phoneIsCleaned() {
        assertEquals("tel:+21698123456", EventIntents.telUri("+216 98 123 456"))
        assertEquals("smsto:98123456", EventIntents.smsUri("98.123-456"))
    }

    @Test fun deepLinkFormat() {
        assertEquals("cruisetunisie://event/abc123", EventIntents.deepLink("abc123"))
    }
}

package dev.nullsect0r.blindspot.car

import dev.nullsect0r.blindspot.car.auto.CarIntents
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CarIntentsTest {
    @Test fun voiceSearchWithPercentOrPlus() {
        assertEquals(CarIntents.Find("Powell's Books"), CarIntents.parse("geo:0,0?q=Powell%27s%20Books"))
        assertEquals(CarIntents.Find("1600 SW 4th"), CarIntents.parse("geo:0,0?q=1600+SW+4th&z=10"))
    }

    @Test fun coordinatesStartAtOnce() {
        val a = CarIntents.parse("geo:45.52,-122.67") as CarIntents.At
        assertEquals(45.52, a.pos.lat, 1e-6)
        val b = CarIntents.parse("geo:0,0?q=45.5,-122.6(School)") as CarIntents.At
        assertEquals("School", b.label); assertEquals(-122.6, b.pos.lon, 1e-6)
    }

    @Test fun nothingUsable() {
        assertNull(CarIntents.parse("geo:0,0"))
        assertNull(CarIntents.parse("https://example.com"))
        assertTrue(CarIntents.parse("geo:0,0?q=") == null)
    }

    /** Assistant's "directions to …" and other apps' navigation links (Ari, v0.1.27). */
    @Test fun googleNavigationLinks() {
        assertEquals(CarIntents.Find("Franklin, NC"), CarIntents.parse("google.navigation:q=Franklin,+NC"))
        assertEquals(CarIntents.Find("Franklin, North Carolina"), CarIntents.parse("google.navigation:q=Franklin%2C%20North%20Carolina&mode=d"))
        val a = CarIntents.parse("google.navigation:q=35.18,-83.38&mode=d") as CarIntents.At
        assertEquals(35.18, a.pos.lat, 1e-6); assertEquals(-83.38, a.pos.lon, 1e-6)
        val b = CarIntents.parse("google.navigation:ll=35.18,-83.38&title=Franklin") as CarIntents.At
        assertEquals("Franklin", b.label)
        assertNull(CarIntents.parse("google.navigation:mode=d"))
        assertEquals(CarIntents.Find("Franklin, NC"), CarIntents.parse("geo:0,0?q=Franklin,+NC"))
    }
}

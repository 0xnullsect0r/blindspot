package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.nav.Fix
import dev.nullsect0r.blindspot.core.nav.Navigator
import dev.nullsect0r.blindspot.core.nav.Pin
import dev.nullsect0r.blindspot.core.nav.PinAlert
import dev.nullsect0r.blindspot.core.nav.PinAlerter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** In-car alerts for Ghost Kit sightings (mobile pins) on the route ahead. */
class PinAlertsTest {
    private val now = 1_766_000_000_000L
    private val start = LatLon(45.2, -123.2)
    /** East 3 km, a point every 50 m. */
    private val line = (0..60).map { Geo.destination(start, 90.0, it * 50.0) }
    private val route = Route(line, 200.0, 3000.0, steps = emptyList())

    private fun pin(id: String, alongM: Double, offM: Double = 0.0, radiusM: Double = 200.0, expires: Long? = now + 86_400_000) =
        Pin(id, Geo.destination(Geo.destination(start, 90.0, alongM), 0.0, offM), "police", radiusM, now - 2 * 3_600_000, expires)

    /** Drives the route at [speed] m/s, a fix a second, and collects every pin alert. */
    private fun drive(pins: List<Pin>, speed: Double = 25.0, alerter: PinAlerter = PinAlerter(), from: Double = 0.0): List<PinAlert> {
        val nav = Navigator(route)
        val hits = PinAlerter.hits(route.points, pins)
        val out = ArrayList<PinAlert>()
        var m = from; var t = now
        while (m <= 3000.0) {
            val p = nav.update(Fix(Geo.destination(start, 90.0, m), t, speedMps = speed, bearingDeg = 90.0))
            alerter.onRoute(hits, p.alongM, speed, t)?.let(out::add)
            m += speed; t += 1000
        }
        return out
    }

    @Test fun pinAheadOnTheRouteAlertsOnceAtTheLeadDistance() {
        val alerts = drive(listOf(pin("gk:ahead", 2000.0, offM = 40.0)))
        assertEquals(listOf("gk:ahead"), alerts.map { it.pin.id })
        // 25 m/s × 30 s = 750 m lead; fixes every 25 m.
        val a = alerts.single()
        assertTrue(a.distanceM in 725.0..750.0, "fired at ${a.distanceM}")
        assertEquals(2000.0, a.alongM, 5.0)
    }

    @Test fun leadGrowsWithSpeedButStaysWithinBounds() {
        val al = PinAlerter()
        assertEquals(400.0, al.leadM(null))
        assertEquals(400.0, al.leadM(5.0))
        assertEquals(900.0, al.leadM(30.0))
        assertEquals(1600.0, al.leadM(70.0))
    }

    @Test fun pinBehindDoesNotAlert() {
        // Navigation starts 1.5 km in; the pin at 500 m is behind.
        assertTrue(drive(listOf(pin("gk:behind", 500.0)), from = 1500.0).isEmpty())
    }

    @Test fun pinOffTheRouteDoesNotAlert() {
        // 600 m north of the line, well beyond its 200 m radius.
        assertTrue(PinAlerter.hits(route.points, listOf(pin("gk:off", 1500.0, offM = 600.0))).isEmpty())
        // Within 150 m but its radius is only 100 m.
        assertTrue(drive(listOf(pin("gk:near", 1500.0, offM = 150.0, radiusM = 100.0))).isEmpty())
    }

    @Test fun expiredPinDoesNotAlert() {
        assertTrue(drive(listOf(pin("gk:old", 1500.0, expires = now - 1))).isEmpty())
        // Expires during the trip, before we get near it.
        assertTrue(drive(listOf(pin("gk:expiring", 2500.0, expires = now + 30_000))).isEmpty())
    }

    @Test fun oncePerPinPerTripAcrossReroutesAndAgainNextTrip() {
        val al = PinAlerter()
        val pins = listOf(pin("gk:a", 1000.0), pin("gk:b", 2200.0))
        assertEquals(listOf("gk:a", "gk:b"), drive(pins, alerter = al).map { it.pin.id })
        // A re-route keeps the memory: nothing alerts twice.
        assertTrue(drive(pins, alerter = al).isEmpty())
        al.reset()
        assertEquals(2, drive(pins, alerter = al).size)
    }

    @Test fun noPinsNoAlerts() {
        assertTrue(PinAlerter.hits(route.points, emptyList()).isEmpty())
        assertNull(PinAlerter().onRoute(emptyList(), 0.0, 20.0, now))
    }
}

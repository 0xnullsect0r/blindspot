package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.nav.Pin
import dev.nullsect0r.blindspot.core.nav.PinAlertTracker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The per-fix pin alert state NavService feeds: firing, the shown alert, its live distance, and re-routes. */
class PinAlertTrackerTest {
    private val now = 1_766_000_000_000L
    private val start = LatLon(45.2, -123.2)
    private fun east(m: Double) = Geo.destination(start, 90.0, m)
    /** East 3 km, a point every 50 m. */
    private val routeA = (0..60).map { east(it * 50.0) }

    /** A detour from the start: north 300 m, east 500 m, back south onto routeA at 500 m, then east along it. */
    private val detour = run {
        val n = Geo.destination(start, 0.0, 300.0)
        listOf(start, n, Geo.destination(n, 90.0, 500.0)) + (10..60).map { east(it * 50.0) }
    }

    /** Due south from the start, nowhere near routeA's pins. */
    private val south = (0..20).map { Geo.destination(start, 180.0, it * 50.0) }

    private fun pin(id: String, alongM: Double) = Pin(id, east(alongM), "police", 50.0, now - 3_600_000, now + 86_400_000)
    private val pins = listOf(pin("gk:500", 500.0))
    private val pinsAt2k = listOf(pin("gk:2000", 2000.0))

    private fun PinAlertTracker.fix(route: List<LatLon>, alongM: Double, p: List<Pin> = pins, speed: Double? = null, off: Boolean = false) =
        onFix(route, route, p, { p }, alongM, speed, off, now)

    @Test fun firesOnceAtTheLeadDistance() {
        val t = PinAlertTracker()
        val fired = (0..120).mapNotNull { i -> t.fix(routeA, i * 25.0, pinsAt2k, speed = 25.0).fired?.let { it to i * 25.0 } }
        assertEquals(1, fired.size)
        val (a, at) = fired.single()
        assertEquals("gk:2000", a.pin.id)
        // 25 m/s x 30 s = 750 m lead.
        assertTrue(a.distanceM in 725.0..750.0, "fired at ${a.distanceM}")
        assertEquals(1250.0, at)
    }

    @Test fun noFireWhileOffRoute() {
        val t = PinAlertTracker()
        assertNull(t.fix(routeA, 200.0, off = true).fired)
        assertNull(t.fix(routeA, 250.0, off = true).shown)
        val u = t.fix(routeA, 250.0)
        assertNotNull(u.fired)
        assertEquals(250.0, u.aheadM!!, 1.0)
    }

    @Test fun passedPinClearsTheShownAlert() {
        val t = PinAlertTracker()
        val a = t.fix(routeA, 200.0).fired
        assertNotNull(a)
        val mid = t.fix(routeA, 450.0)
        assertSame(a, mid.shown)
        assertNull(mid.fired)
        assertEquals(50.0, mid.aheadM!!, 1.0)
        val past = t.fix(routeA, 510.0)
        assertNull(past.shown)
        assertNull(past.aheadM)
        assertNull(t.fix(routeA, 600.0).fired)
    }

    @Test fun rerouteKeepsTheShownAlertOnTheNewRoute() {
        val t = PinAlertTracker()
        val a = t.fix(routeA, 150.0).fired
        assertNotNull(a)
        assertEquals(500.0, a.alongM, 1.0)
        // Re-routed onto the detour: the pin is now 300 + 500 + 300 = 1100 m along.
        val r = t.fix(detour, 0.0)
        assertNull(r.fired) // once per pin per trip
        assertSame(a, r.shown)
        assertEquals(1100.0, r.aheadM!!, 2.0)
        // 600 m into the detour is past the old route's 500 m but still 500 m short of the pin.
        val later = t.fix(detour, 600.0)
        assertSame(a, later.shown)
        assertEquals(500.0, later.aheadM!!, 2.0)
        assertNull(t.fix(detour, 1110.0).shown)
    }

    @Test fun rerouteThatNoLongerPassesThePinClearsIt() {
        val t = PinAlertTracker()
        assertNotNull(t.fix(routeA, 150.0).fired)
        val r = t.fix(south, 0.0)
        assertNull(r.shown)
        assertNull(r.aheadM)
        assertNull(t.fix(south, 100.0).fired)
    }

    @Test fun firedPinDoesNotAlertAgainAfterARerouteButDoesNextTrip() {
        val t = PinAlertTracker()
        assertNotNull(t.fix(routeA, 150.0).fired)
        assertNull(t.fix(routeA, 510.0).shown)
        assertTrue((0..40).none { t.fix(detour, it * 25.0).fired != null })
        t.reset()
        assertNotNull(t.fix(routeA, 150.0).fired)
    }

    @Test fun dismissHidesOnlyThatAlert() {
        val t = PinAlertTracker()
        val a = t.fix(routeA, 150.0).fired!!
        t.dismiss(a.copy())
        assertSame(a, t.shown)
        t.dismiss(a)
        assertNull(t.fix(routeA, 200.0).shown)
    }

    @Test fun hitsRecomputedOnlyWhenRouteOrPinsChange() {
        val t = PinAlertTracker()
        var calls = 0
        fun fix(route: List<LatLon>, key: Any, alongM: Double) = t.onFix(route, route, key, { calls++; pins }, alongM, null, false, now)
        val key = Any()
        repeat(5) { fix(routeA, key, it * 10.0) }
        assertEquals(1, t.hitsComputed); assertEquals(1, calls)
        val key2 = Any()
        fix(routeA, key2, 60.0); fix(routeA, key2, 70.0)
        assertEquals(2, t.hitsComputed); assertEquals(2, calls)
        fix(detour, key2, 0.0); fix(detour, key2, 10.0)
        assertEquals(3, t.hitsComputed); assertEquals(3, calls)
        t.reset()
        fix(detour, key2, 20.0)
        assertEquals(4, t.hitsComputed)
    }
}

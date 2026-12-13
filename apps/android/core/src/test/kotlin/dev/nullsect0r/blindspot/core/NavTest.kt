package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.core.avoid.Voice
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.gpx.Gpx
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.core.nav.AlertLevel
import dev.nullsect0r.blindspot.core.nav.AlertSettings
import dev.nullsect0r.blindspot.core.nav.Alerter
import dev.nullsect0r.blindspot.core.nav.Fix
import dev.nullsect0r.blindspot.core.nav.Navigator
import dev.nullsect0r.blindspot.core.search.Coordinates
import dev.nullsect0r.blindspot.core.search.PlusCode
import dev.nullsect0r.blindspot.core.share.RouteLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavTest {
    private val a = LatLon(45.2, -123.2)
    private val corner = Geo.destination(a, 90.0, 1000.0)
    private val b = Geo.destination(corner, 0.0, 1000.0)

    /** East 1 km, turn left, north 1 km. Points every 50 m. */
    private fun lRoute(): Route {
        val east = (0..20).map { Geo.destination(a, 90.0, it * 50.0) }
        val north = (1..20).map { Geo.destination(corner, 0.0, it * 50.0) }
        val pts = east + north
        return Route(
            pts, 160.0, 2000.0,
            steps = listOf(
                Step("Drive east on Baker Street.", "depart", null, "Baker Street", null, 1000.0, 80.0, 0,
                    voice = listOf(Voice(1000.0, "Drive east on Baker Street."), Voice(400.0, "In a quarter mile, turn left onto 3rd Street."), Voice(60.0, "Turn left onto 3rd Street."))),
                Step("Turn left onto 3rd Street.", "turn", "left", "3rd Street", null, 1000.0, 80.0, 20,
                    voice = listOf(Voice(100.0, "You will arrive at your destination."))),
                Step("You have arrived.", "arrive", null, null, null, 0.0, 0.0, pts.lastIndex),
            ),
            maxSpeedKmh = List(pts.size - 1) { if (it < 20) 56.0 else 40.0 },
        )
    }

    @Test fun simulatedDriveFollowsStepsSpeaksOnceAndArrives() {
        val r = lRoute()
        val nav = Navigator(r)
        val spoken = ArrayList<String>()
        var t = 0L
        var last = nav.update(Fix(a, t))
        last.speak?.let(spoken::add)
        // Drive along the line every 10 m with a little GPS noise.
        val line = r.points
        for (i in 1 until line.size) {
            val seg = Geo.distance(line[i - 1], line[i]); val brg = Geo.bearing(line[i - 1], line[i])
            var d = 10.0
            while (d <= seg) {
                val p = Geo.destination(Geo.destination(line[i - 1], brg, d), brg + 90, if ((d / 10).toInt() % 2 == 0) 4.0 else -4.0)
                t += 1000
                last = nav.update(Fix(p, t, 5.0, 10.0, brg))
                last.speak?.let(spoken::add)
                assertTrue(!last.offRoute)
                d += 10.0
            }
        }
        assertEquals(listOf("Drive east on Baker Street.", "In a quarter mile, turn left onto 3rd Street.", "Turn left onto 3rd Street.", "You will arrive at your destination."), spoken)
        assertTrue(last.arrived)
        assertEquals(2, last.stepIndex)
    }

    @Test fun maneuverDistanceAndSpeedLimit() {
        val nav = Navigator(lRoute())
        val p = nav.update(Fix(Geo.destination(a, 90.0, 300.0), 0, speedMps = 10.0, bearingDeg = 90.0))
        assertEquals(700.0, p.toManeuverM, 3.0)
        assertEquals("3rd Street", p.next!!.name)
        assertEquals(56.0, p.speedLimitKmh)
        assertEquals(1700.0, p.remainingM, 3.0)
    }

    @Test fun missedTurnIsOffRouteAfterThreeFixes() {
        val nav = Navigator(lRoute())
        var t = 0L
        for (d in listOf(800.0, 900.0, 1000.0)) nav.update(Fix(Geo.destination(a, 90.0, d), t++, speedMps = 12.0, bearingDeg = 90.0))
        // Carried straight on past the corner.
        val beyond = listOf(1080.0, 1120.0, 1160.0, 1200.0).map { nav.update(Fix(Geo.destination(a, 90.0, it), t++, speedMps = 12.0, bearingDeg = 90.0)) }
        assertTrue(!beyond[0].offRoute)
        assertTrue(beyond.last().offRoute)
    }

    @Test fun parallelStreetABlockAwayIsOffRoute() {
        val nav = Navigator(lRoute())
        var t = 0L
        nav.update(Fix(a, t++, accuracyM = 10.0))
        // Driving east on a street 80 m north of the route.
        val p = (1..8).map { nav.update(Fix(Geo.destination(Geo.destination(a, 0.0, 80.0), 90.0, it * 60.0), t++, accuracyM = 10.0, speedMps = 12.0, bearingDeg = 90.0)) }
        assertTrue(p.last().offRoute)
    }

    @Test fun routeCameraAlertsFireFarThenNearOnce() {
        val al = Alerter(AlertSettings(farM = 400.0, nearM = 120.0))
        val c = Camera("c", a, brand = "Flock Safety")
        assertNull(al.onRoute(listOf(c to 600.0)))
        assertEquals(AlertLevel.FAR, al.onRoute(listOf(c to 390.0))!!.level)
        assertNull(al.onRoute(listOf(c to 300.0)))
        assertEquals(AlertLevel.NEAR, al.onRoute(listOf(c to 100.0))!!.level)
        assertNull(al.onRoute(listOf(c to 50.0)))
        val muted = Alerter(AlertSettings(mutedBrands = setOf("Flock Safety")))
        assertNull(muted.onRoute(listOf(c to 100.0)))
    }

    @Test fun freeDriveAlertsOnlyForCamerasAhead() {
        val ahead = Camera("ahead", Geo.destination(a, 90.0, 300.0))
        val behind = Camera("behind", Geo.destination(a, 270.0, 200.0))
        val idx = CameraIndex(listOf(ahead, behind), ZoneSettings())
        val al = Alerter()
        val alert = assertNotNull(al.freeDrive(Fix(a, 0, speedMps = 15.0, bearingDeg = 90.0), idx))
        assertEquals("ahead", alert.camera.id)
        assertNull(al.freeDrive(Fix(a, 1, speedMps = 15.0, bearingDeg = 90.0), idx))
        assertNull(Alerter().freeDrive(Fix(a, 0, speedMps = 15.0, bearingDeg = 270.0 + 90), idx)?.takeIf { it.camera.id == "ahead" })
    }

    @Test fun quietHoursWrapMidnight() {
        val s = AlertSettings(quietStartMin = 22 * 60, quietEndMin = 6 * 60)
        assertTrue(s.quietAt(23 * 60)); assertTrue(s.quietAt(5 * 60)); assertTrue(!s.quietAt(12 * 60))
    }

    @Test fun coordinates() {
        assertEquals(LatLon(45.21, -123.19), Coordinates.parse("45.21, -123.19"))
        assertEquals(LatLon(45.21, -123.19), Coordinates.parse("45.21 -123.19"))
        val dms = Coordinates.parse("45°12'36\"N 123°11'24\"W")!!
        assertEquals(45.21, dms.lat, 1e-6); assertEquals(-123.19, dms.lon, 1e-6)
        val dm = Coordinates.parse("N 45 12.6 W 123 11.4") ?: Coordinates.parse("45 12.6N 123 11.4W")!!
        assertEquals(45.21, dm.lat, 1e-6)
        assertEquals(LatLon(45.5, -122.6), Coordinates.parse("geo:45.5,-122.6?z=12"))
        assertNull(Coordinates.parse("Main Street"))
        assertNull(Coordinates.parse("91, 10"))
    }

    @Test fun plusCodes() {
        val g = PlusCode.decode("849VCWC8+R9")!!
        assertEquals(37.4220625, g.lat, 1e-6); assertEquals(-122.0840625, g.lon, 1e-6)
        val short = PlusCode.decode("CWC8+R9 Mountain View", LatLon(37.4, -122.1))!!
        assertEquals(g.lat, short.lat, 1e-6); assertEquals(g.lon, short.lon, 1e-6)
        assertEquals("849VCWC8+R7", PlusCode.encode(37.42206, -122.08431))
    }

    @Test fun gpxRoundTrip() {
        val r = lRoute()
        val xml = Gpx.write("Home & work", r, a, b)
        assertTrue("Home &amp; work" in xml)
        val p = Gpx.parse(xml)
        assertEquals("Home & work", p.name)
        assertEquals(r.points.size, p.track.size)
        assertEquals(3, p.routePoints.size)
        assertEquals(2, p.waypoints.size)
        assertEquals(3, Gpx.stops(p).size)
        assertEquals(10, Gpx.stops(p.copy(routePoints = emptyList())).size)
    }

    @Test fun routeLinkRoundTrip() {
        val l = RouteLink(listOf(a, corner, b), listOf("Home", null, "Café Ñ"), OptionKind.BALANCED, 250, true)
        val back = RouteLink.parse(l.toUri())!!
        assertEquals(3, back.stops.size)
        assertEquals("Café Ñ", back.names[2])
        assertEquals(OptionKind.BALANCED, back.option)
        assertEquals(250, back.rangeFt)
        assertTrue(Geo.distance(back.stops[1], corner) < 2)
        assertNotNull(RouteLink.parse(l.toUri("https://blindspot.aricummings.com/r")))
    }
}

package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.DetourBudget
import dev.nullsect0r.blindspot.core.avoid.Exposure
import dev.nullsect0r.blindspot.core.avoid.Scoring
import dev.nullsect0r.blindspot.core.feed.CameraFeed
import dev.nullsect0r.blindspot.core.feed.Merge
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.Polyline
import dev.nullsect0r.blindspot.core.geo.RTree
import dev.nullsect0r.blindspot.core.geo.Zones
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreTest {
    private val here = LatLon(45.21, -123.19)

    @Test fun budgetAndExposure() {
        val b = DetourBudget()
        assertTrue(b.fits(1000.0, 1300.0)); assertTrue(!b.fits(1000.0, 1301.0))
        assertTrue(b.fits(6000.0, 7200.0)); assertTrue(!b.fits(6000.0, 7201.0)) // 20 min cap
        assertTrue(DetourBudget.NO_LIMIT.fits(1.0, 1e9))
        assertEquals(listOf(Exposure.LOW, Exposure.MEDIUM, Exposure.MEDIUM, Exposure.HIGH, Exposure.HIGH, Exposure.EXTREME), listOf(0, 1, 2, 3, 5, 6).map(Exposure::of))
    }

    @Test fun parsesValhallaOsrmAndJoinsLegs() {
        val pts = listOf(LatLon(45.2, -123.2), LatLon(45.2, -123.19), LatLon(45.21, -123.19))
        val geo = Polyline.encode(pts)
        val body = """{"code":"Ok","waypoints":[{"location":[-123.2,45.2]},{"location":[-123.19,45.21]}],"routes":[{"geometry":"$geo","distance":1900.5,"duration":150.0,"weight":160,"weight_name":"auto","legs":[{"steps":[
            {"name":"Baker St","distance":780,"duration":60,"maneuver":{"type":"depart","instruction":"Drive east on Baker St.","location":[-123.2,45.2]}},
            {"name":"","ref":"OR 99W","distance":1110,"duration":90,"maneuver":{"type":"turn","modifier":"left","instruction":"Turn left onto OR 99W.","location":[-123.19,45.2]}},
            {"name":"","distance":0,"duration":0,"maneuver":{"type":"arrive","instruction":"You have arrived.","location":[-123.19,45.21]}}],
            "annotation":{"maxspeed":[{"speed":35,"unit":"mph"},{"unknown":true}]}}]}]}"""
        val r = ValhallaEngine({ _, _ -> body }).parseOsrm(body)!!.single()
        assertEquals(150.0, r.durationS)
        assertEquals(listOf(0, 1, 2), r.steps.map { it.shapeIndex })
        assertEquals("Baker St", r.streetAt(0)); assertEquals("OR 99W", r.streetAt(1))
        assertEquals(56.3, r.maxSpeedKmh!![0]!!, 0.1)
        val joined = ValhallaEngine.combineOsrm(listOf(r.raw!!, r.raw!!))
        val j = ValhallaEngine({ _, _ -> joined }).parseOsrm(joined)!!.single()
        assertEquals(300.0, j.durationS)
        assertEquals(5, j.points.size)
        assertEquals(6, j.steps.size)
    }

    @Test fun requestCarriesExclusionsAndThroughPoints() {
        val e = ValhallaEngine({ _, _ -> "" })
        val json = e.requestJson(dev.nullsect0r.blindspot.core.avoid.RouteRequest(listOf(here, LatLon(45.3, -123.1), LatLon(45.4, -123.0)), exclude = listOf(listOf(here, LatLon(45.0, -123.0), here)), headingDeg = 91.0))
        assertTrue("\"exclude_polygons\":[[[-123.19,45.21]" in json)
        assertTrue("\"type\":\"through\"" in json)
        assertTrue("\"heading\":91" in json)
        assertTrue("\"format\":\"osrm\"" in json)
    }
}

class AppUpdateTest {
    @Test fun versions() {
        kotlin.test.assertEquals(10203, dev.nullsect0r.blindspot.core.update.AppUpdate.versionCode("v1.2.3"))
        kotlin.test.assertNull(dev.nullsect0r.blindspot.core.update.AppUpdate.versionCode("v1.2.3-rc1"))
        kotlin.test.assertTrue(dev.nullsect0r.blindspot.core.update.AppUpdate.isNewer("v0.2.0", 100))
        kotlin.test.assertTrue(!dev.nullsect0r.blindspot.core.update.AppUpdate.isNewer("v9.0.0", 1))
        kotlin.test.assertEquals("Blindspot-0.2.0.apk", dev.nullsect0r.blindspot.core.update.AppUpdate.pickApk("v0.2.0", listOf("SHA256SUMS", "Blindspot-0.2.0.apk", "Blindspot-0.2.0.aab")))
        kotlin.test.assertEquals("abc", dev.nullsect0r.blindspot.core.update.AppUpdate.sha256For("ABC  Blindspot-0.2.0.apk\ndef  x", "Blindspot-0.2.0.apk"))
    }
}

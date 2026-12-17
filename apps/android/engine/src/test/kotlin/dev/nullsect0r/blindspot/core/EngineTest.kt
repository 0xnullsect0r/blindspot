package dev.nullsect0r.blindspot.core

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
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The engine's own tests (moved from core's CoreTest unchanged when the engine was split out). */
class EngineTest {
    private val here = LatLon(45.21, -123.19)

    @Test fun directionsParse() {
        assertEquals(listOf(90.0), CameraFeed.parseDirections("90"))
        assertEquals(listOf(0.0, 180.0), CameraFeed.parseDirections("0;180"))
        assertEquals(listOf(45.0), CameraFeed.parseDirections("NE"))
        assertEquals(listOf(90.0), CameraFeed.parseDirections("45-135"))
        assertEquals(listOf(0.0), CameraFeed.parseDirections("350-10"))
        assertEquals(listOf(270.0), CameraFeed.parseDirections("-90"))
        assertEquals(emptyList(), CameraFeed.parseDirections("forward"))
        assertEquals(emptyList(), CameraFeed.parseDirections(null))
    }

    @Test fun feedRoundTripAndSkipsBadFeatures() {
        val cams = listOf(
            Camera("osm:node/1", here, listOf(10.0, 190.0), brand = "Flock Safety", operator = "City", zone = "traffic"),
            Camera("gk:abc", LatLon(45.3, -123.2), source = CameraSource.GHOSTKIT, confidence = 0.8, verified = true),
        )
        val text = CameraFeed.write(cams).replace("\"features\":[", "\"features\":[{\"type\":\"Feature\",\"geometry\":null},")
        val back = CameraFeed.parse(text)
        assertEquals(1, back.skipped)
        assertEquals(cams.map { it.id }, back.cameras.map { it.id })
        assertEquals(listOf(10.0, 190.0), back.cameras[0].directions)
        assertEquals("Flock Safety", back.cameras[0].brand)
        assertEquals(CameraSource.GHOSTKIT, back.cameras[1].source)
        assertTrue(back.cameras[1].verified)
    }

    @Test fun ghostKitFeedWithoutSourceIsRecognised() {
        val t = """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[-123.1,45.2]},"properties":{"id":"gk:1","directions":"90"}}]}"""
        val c = CameraFeed.parse(t).cameras.single()
        assertEquals(CameraSource.GHOSTKIT, c.source)
        assertEquals(listOf(90.0), c.directions)
        assertEquals(0.8, c.confidence)
    }

    @Test fun deltaAppliesAddsChangesAndRemovals() {
        val base = listOf(Camera("osm:node/1", here), Camera("osm:node/2", here), Camera("osm:node/3", here))
        val d = CameraFeed.parseDelta(
            """{"schema":"blindspot-cameras-delta/1","base_build":"b","added":[{"type":"Feature","geometry":{"type":"Point","coordinates":[-123.0,45.0]},"properties":{"id":"osm:node/2","source":"osm","brand":"X"}},{"type":"Feature","geometry":{"type":"Point","coordinates":[-123.0,45.0]},"properties":{"id":"osm:node/9","source":"osm"}}],"removed":["osm:node/3"]}""",
        )
        val out = CameraFeed.apply(base, d).associateBy { it.id }
        assertEquals(setOf("osm:node/1", "osm:node/2", "osm:node/9"), out.keys)
        assertEquals("X", out["osm:node/2"]!!.brand)
    }

    @Test fun mergeRule() {
        val osm = Camera("osm:node/1", here, listOf(90.0), brand = "Flock Safety")
        val gkSame = Camera("gk:1", Geo.destination(here, 0.0, 15.0), listOf(110.0), source = CameraSource.GHOSTKIT, confidence = 0.8, verified = true)
        val gkFar = Camera("gk:2", Geo.destination(here, 0.0, 25.0), listOf(90.0), source = CameraSource.GHOSTKIT)
        val gkOtherWay = Camera("gk:3", Geo.destination(here, 90.0, 5.0), listOf(270.0), source = CameraSource.GHOSTKIT)
        val userNoDir = Camera("user:1", Geo.destination(here, 180.0, 10.0), source = CameraSource.USER)
        val osm2 = Camera("osm:node/2", Geo.destination(here, 0.0, 100.0), listOf(90.0))
        val m = Merge.merge(listOf(osm, osm2), listOf(gkSame, gkFar, gkOtherWay), listOf(userNoDir))
        val first = m.first { it.id == "osm:node/1" }
        assertEquals(here, first.pos) // OSM wins on position
        assertEquals(setOf("osm:node/1", "gk:1", "user:1"), first.ids.toSet())
        assertEquals(setOf(CameraSource.OSM, CameraSource.GHOSTKIT, CameraSource.USER), first.sources)
        assertEquals(listOf(90.0), first.directions) // 110 is within 30° of 90: same direction
        assertTrue(first.verified)
        assertEquals(4, m.size) // osm1(+gk1+user1), osm2, gk2, gk3
    }

    @Test fun polylineRoundTrip() {
        val pts = listOf(LatLon(45.2, -123.19), LatLon(45.21234, -123.18765), LatLon(45.3, -123.0))
        val back = Polyline.decode(Polyline.encode(pts))
        pts.zip(back).forEach { (a, b) -> assertTrue(Geo.distance(a, b) < 0.2) }
        assertEquals(listOf(LatLon(38.5, -120.2), LatLon(40.7, -120.95), LatLon(43.252, -126.453)), Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5))
    }

    @Test fun rtreeMatchesBruteForce() {
        val rnd = Random(4)
        val boxes = (0 until 3000).map { val x = rnd.nextDouble(-124.0, -122.0); val y = rnd.nextDouble(44.0, 46.0); BBox(x, y, x + 0.01, y + 0.01) to it }
        val t = RTree(boxes)
        repeat(50) {
            val x = rnd.nextDouble(-124.0, -122.0); val y = rnd.nextDouble(44.0, 46.0)
            val q = BBox(x, y, x + 0.1, y + 0.1)
            assertEquals(boxes.filter { it.first.intersects(q) }.map { it.second }.toSet(), t.query(q).toSet())
        }
    }

    @Test fun zonesHaveTheRightSize() {
        val c = Camera("c", here, listOf(90.0))
        val z = Zones.forCamera(c, ZoneSettings(rangeM = 100.0)).single()
        assertTrue(z.contains(Geo.destination(here, 90.0, 95.0)))
        assertTrue(z.contains(Geo.destination(here, 120.0, 95.0)))      // inside the 70° cone (±35)
        assertTrue(!z.contains(Geo.destination(here, 130.0, 95.0)))     // outside it
        assertTrue(z.contains(Geo.destination(here, 270.0, 10.0)))      // the pole disc
        assertTrue(!z.contains(Geo.destination(here, 270.0, 20.0)))
        assertEquals(2, Zones.forCamera(c.copy(directions = listOf(0.0, 180.0)), ZoneSettings()).size)
        val disc = Zones.forCamera(Camera("d", here), ZoneSettings(rangeM = 100.0)).single()
        assertTrue(disc.contains(Geo.destination(here, 222.0, 95.0)))
    }

    @Test fun rangeSliderFeet() {
        assertEquals(9.144, ZoneSettings.feetToM(30), 1e-9)
        assertEquals(250, ZoneSettings.mToFeet(75.0))
    }

    @Test fun proximityPenaltyMatchesFlockHopper() {
        val a = Geo.destination(here, 270.0, 500.0); val b = Geo.destination(here, 90.0, 500.0)
        val idx = CameraIndex(listOf(Camera("on", here), Camera("near", Geo.destination(here, 0.0, 75.0)), Camera("far", Geo.destination(here, 0.0, 200.0))), ZoneSettings())
        assertEquals(800.0 + 400.0, Scoring.proximityPenalty(listOf(a, b), idx), 2.0)
    }
}

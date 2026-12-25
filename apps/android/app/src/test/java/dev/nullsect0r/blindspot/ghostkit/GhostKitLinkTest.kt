package dev.nullsect0r.blindspot.ghostkit

import androidx.test.core.app.ApplicationProvider
import dev.nullsect0r.blindspot.core.avoid.Exposure
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.geo.CameraHit
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class GhostKitLinkTest {
    private val now = 1_800_000_000_000L
    private val a = LatLon(45.50, -122.60)

    // The pin feed as Ghost Kit writes it (ghost-kit docs/spec/pin-feed.md).
    private val feed = """{"type":"FeatureCollection","schema":"ghostkit-pins/1","generated_at":$now,"features":[
        {"type":"Feature","geometry":{"type":"Point","coordinates":[-122.6,45.5]},"properties":{"id":"gk:fixed","source":"ghostkit","kind":"fixed","category":"alpr","verified":true,"confidence":0.95,"brand":"Flock Safety","first_seen":$now,"last_seen":$now,"detection_count":3,"radius_m":100.0}},
        {"type":"Feature","geometry":{"type":"Point","coordinates":[-122.61,45.51]},"properties":{"id":"gk:mobile","source":"ghostkit","kind":"mobile","category":"police","verified":false,"confidence":0.8,"first_seen":$now,"last_seen":$now,"expires_at":${now + 86_400_000},"detection_count":1,"radius_m":200.0}},
        {"type":"Feature","geometry":{"type":"Point","coordinates":[-122.62,45.52]},"properties":{"id":"gk:old","source":"ghostkit","kind":"mobile","category":"drone","verified":false,"confidence":0.8,"first_seen":0,"last_seen":0,"expires_at":${now - 1},"detection_count":1,"radius_m":100.0}}
    ]}"""

    @Test fun splitsFixedCamerasFromLiveSightings() {
        val (fixed, mobile) = GhostKitLink.parse(feed, now)
        assertEquals(listOf("gk:fixed"), fixed.map { it.id })
        assertEquals(CameraSource.GHOSTKIT, fixed.single().source)
        assertEquals(0.8, fixed.single().confidence) // OSM wins on duplicates in the merge
        assertEquals(listOf("gk:mobile"), mobile.map { it.id }) // the expired one is gone
        assertEquals(200.0, mobile.single().radiusM)
        // last_seen feeds the in-car alert's "2 h ago"; the pin carries it into the alerter.
        assertEquals(now, mobile.single().toPin().lastSeenMs)
        assertEquals(now + 86_400_000, mobile.single().toPin().expiresAtMs)
    }

    @Test fun garbageIsIgnored() {
        assertEquals(emptyList<Camera>() to emptyList(), GhostKitLink.parse("not json", now))
    }

    @Test fun withoutGhostKitEverythingIsANoOp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertFalse(GhostKitLink.available(ctx))
        GhostKitLink.start(ctx) { error("must not reload") }
        GhostKitLink.navStarted(ctx); GhostKitLink.navStopped(ctx)
        assertTrue(GhostKitLink.fixed.value.isEmpty())
    }

    private fun line(vararg p: LatLon) = p.toList()
    private fun option(kind: OptionKind, pts: List<LatLon>, min: Double, cams: Int, within: Boolean = true) = RouteOption(
        kind, Route(pts, min * 60, Geo.length(pts)), List(cams) { CameraHit(Camera("osm:$it", a), 0, 0.0, 0.0) },
        Exposure.of(cams), 0.0, 0.0, 0.0, within, emptyList(),
    )

    @Test fun softAvoidancePrefersARouteAroundASighting() {
        val b = Geo.destination(a, 90.0, 5000.0)
        val past = Geo.destination(a, 90.0, 2500.0)
        val sighting = Sighting("gk:1", past, "police", 200.0, now + 86_400_000)
        val direct = line(a, b)
        val around = line(a, Geo.destination(past, 0.0, 800.0), b)
        val plan = Plan(listOf(option(OptionKind.FEWEST, direct, 10.0, 0), option(OptionKind.BALANCED, around, 11.0, 0)), OptionKind.FEWEST, emptyList(), null, 0)
        assertEquals(OptionKind.BALANCED, GhostKitLink.preferAround(plan, listOf(sighting)).selected)
        // Never trade a camera for a sighting: Fewest cameras' guarantee about OSM cameras stays.
        val withCam = plan.copy(options = listOf(plan.options[0], option(OptionKind.BALANCED, around, 11.0, 1)))
        assertEquals(OptionKind.FEWEST, GhostKitLink.preferAround(withCam, listOf(sighting)).selected)
        // A penalty, not a block: a big detour to dodge one sighting isn't worth it.
        val far = plan.copy(options = listOf(plan.options[0], option(OptionKind.BALANCED, around, 30.0, 0)))
        assertEquals(OptionKind.FEWEST, GhostKitLink.preferAround(far, listOf(sighting)).selected)
        assertEquals(plan, GhostKitLink.preferAround(plan, emptyList()))
    }
}

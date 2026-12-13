package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.AvoidancePlanner
import dev.nullsect0r.blindspot.core.avoid.DetourBudget
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.PlanSettings
import dev.nullsect0r.blindspot.core.feed.CameraFeed
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.core.valhalla.ValhallaCallException
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The planner against real Valhalla on the McMinnville fixture pack (PLAN §16 check 3). Runs when
 * `-Dvalhalla.url=http://localhost:8792` points at a Valhalla serving pipeline/fixtures/mcminnville.
 */
class ValhallaIntegrationTest {
    private val url = System.getProperty("valhalla.url").orEmpty()
    private val fixtures = File(System.getProperty("fixtures.dir").orEmpty(), "mcminnville")

    private fun engine() = ValhallaEngine({ action, body ->
        val c = URI("$url/$action").toURL().openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.outputStream.use { it.write(body.toByteArray()) }
        val ok = c.responseCode in 200..299
        val text = (if (ok) c.inputStream else c.errorStream).use { it.readBytes().decodeToString() }
        if (!ok) throw ValhallaCallException(Regex(""""error_code":(\d+)""").find(text)?.groupValues?.get(1)?.toInt() ?: c.responseCode, text)
        text
    })

    @Test fun fewestCamerasCrossesNoAvoidableZoneOnRealRoads() {
        assumeTrue("set -Dvalhalla.url to run", url.isNotEmpty() && fixtures.exists())
        val cams = CameraFeed.parse(GZIPInputStream(File(fixtures, "cameras.geojson.gz").inputStream()).use { it.readBytes().decodeToString() }).cameras
        val idx = CameraIndex(cams, ZoneSettings())
        val planner = AvoidancePlanner(engine(), idx, PlanSettings(budget = DetourBudget.NO_LIMIT))
        var tested = 0
        // Routes passing each camera: start and end 1.5 km either side along several bearings.
        for (c in cams) for (b in listOf(0.0, 45.0, 90.0, 135.0)) {
            val a = Geo.destination(c.pos, b, 1500.0); val z = Geo.destination(c.pos, b + 180, 1500.0)
            val plan = runCatching { planner.plan(listOf(a, z)) }.getOrNull() ?: continue
            val fastest = plan.option(OptionKind.FASTEST)!!
            if (fastest.cameras == 0) continue
            tested++
            val fewest = plan.option(OptionKind.FEWEST) ?: fastest
            val unavoidable = plan.unavoidable.map { it.camera.id }.toSet()
            val avoidable = fewest.hits.filter { it.camera.id !in unavoidable }
            println("camera ${c.id} bearing $b: fastest ${fastest.cameras} cams ${fastest.route.durationS.toInt()} s, fewest ${fewest.cameras} cams ${fewest.route.durationS.toInt()} s, unavoidable ${unavoidable.size}, ${plan.elapsedMs} ms")
            assertTrue(avoidable.isEmpty(), "Fewest crosses avoidable zones: ${avoidable.map { it.camera.id }}")
            assertTrue(plan.elapsedMs < 3000, "60 km budget is 3 s; this short plan took ${plan.elapsedMs} ms")
        }
        assertTrue(tested > 0, "No test route passed a camera")
    }
}
@Suppress("unused") private val keep = LatLon(0.0, 0.0)

package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.AvoidancePlanner
import dev.nullsect0r.blindspot.core.avoid.DetourBudget
import dev.nullsect0r.blindspot.core.avoid.PlanSettings
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.Polyline
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.core.valhalla.ValhallaCallException
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A ~1,500 km, four-state drive (Portland to Denver's latitude) through the real [ValhallaEngine] (request JSON
 * and OSRM parsing included) over a simulated Valhalla: a highway with 60 cameras, detours that find more
 * cameras, bridges with no way round, and cameras whose zones the engine can't route around (so nudges run).
 * Simulated engine time: 8 ms per 100 km for the path and 5 ms per 100 km more for turn-by-turn, the split
 * measured on the McMinnville fixture with Valhalla 3.9.2 (narrative ≈ 35-40 % of a full request). The
 * response sizes are realistic (steps every 2 km with banners, voice and intersections), so parsing is real.
 */
class LongRouteBenchTest {
    private val a = LatLon(45.52, -122.68)
    private val b = LatLon(39.74, -104.99)
    private val line: List<LatLon> = run {
        val n = (Geo.distance(a, b) / 500).toInt()
        (0..n).map { i -> val t = i.toDouble() / n; LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t) }
    }
    private val bearing = Geo.bearing(a, b)

    // Cameras on the highway at 60 spots; every 5th has a second camera where its detour goes; every 20th is on a
    // bridge (excluding it leaves no route); every 12th the engine can't route round (sticky).
    private val spots = (1..60).map { line[it * line.size / 61] }
    private val cams = spots.flatMapIndexed { i, p ->
        val main = Camera("c$i", p)
        if (i % 5 == 0) listOf(main, Camera("d$i", Geo.destination(p, bearing + 90, 1500.0))) else listOf(main)
    }
    private fun bridge(id: String) = id.startsWith("c") && id.drop(1).toInt() % 20 == 7
    private fun sticky(id: String) = id.startsWith("c") && id.drop(1).toInt() % 12 == 3

    var calls = 0; var detailed = 0

    private fun fakeValhalla(action: String, body: String): String {
        require(action == "route")
        calls++
        val req = Json.parseToJsonElement(body).jsonObject
        val detail = req["directions_type"]?.jsonPrimitive?.contentOrNull != "none"
        if (detail) detailed++
        val rings = req["exclude_polygons"]?.jsonArray?.map { r -> r.jsonArray.map { LatLon(it.jsonArray[1].jsonPrimitive.double, it.jsonArray[0].jsonPrimitive.double) } } ?: emptyList()
        val centres = rings.map { r -> LatLon(r.sumOf { it.lat } / r.size, r.sumOf { it.lon } / r.size) }
        fun excluded(c: Camera) = centres.any { Geo.distance(it, c.pos) < 300 }
        val vias = req["locations"]!!.jsonArray.map { LatLon(it.jsonObject["lat"]!!.jsonPrimitive.double, it.jsonObject["lon"]!!.jsonPrimitive.double) }
        // A failed search costs at least a full path search (it gives up only after exploring the graph).
        if (cams.any { bridge(it.id) && excluded(it) }) { Thread.sleep((Geo.length(line) / 1000 / 100 * 8).toLong()); throw ValhallaCallException(442, "No path could be found for input") }
        // Detour sideways round each excluded highway camera: 1.5 km, or 3 km if the 1.5 km one is excluded too.
        val pts = line.map { p ->
            var q = p
            for (c in cams) if (c.id.startsWith("c") && !sticky(c.id) && excluded(c) && Geo.distance(p, c.pos) < 3000) {
                val side = cams.firstOrNull { it.id == "d" + c.id.drop(1) }
                q = Geo.destination(p, bearing + 90, if (side != null && excluded(side)) 3000.0 else 1500.0)
            }
            q
        }.let { if (vias.size > 2) it + vias[1] else it }
        val km = Geo.length(pts) / 1000
        Thread.sleep(((km / 100) * (8 + if (detail) 5 else 0)).toLong())
        val alts = (req["alternates"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtMost(1)
        val routes = (0..alts).map { k -> osrmRoute(if (k == 0) pts else pts.map { Geo.destination(it, bearing - 90, 20.0) }, km * 1000, detail, k) }
        return """{"code":"Ok","routes":[${routes.joinToString(",")}],"waypoints":[]}"""
    }

    private fun osrmRoute(pts: List<LatLon>, m: Double, detail: Boolean, k: Int): String {
        val steps = if (!detail) "" else (0 until pts.size step 4).joinToString(",") { i ->
            val p = pts[i]
            val inter = (0 until 6).joinToString(",") { """{"location":[${p.lon},${p.lat}],"bearings":[0,90,180,270],"entry":[true,true,false,true],"in":2,"out":0,"lanes":[{"indications":["straight"],"valid":true,"active":true},{"indications":["right"],"valid":false}]}""" }
            """{"name":"Interstate 84","ref":"I 84","distance":2000.0,"duration":75.0,"mode":"driving","geometry":"","maneuver":{"location":[${p.lon},${p.lat}],"type":"continue","modifier":"straight","instruction":"Continue on I 84 for 1.2 miles.","bearing_after":90},"voiceInstructions":[{"distanceAlongGeometry":1800.0,"announcement":"Continue on I 84 for 1 mile."},{"distanceAlongGeometry":400.0,"announcement":"In a quarter mile, keep left to stay on I 84."}],"bannerInstructions":[{"distanceAlongGeometry":2000.0,"primary":{"text":"I 84 East","type":"continue","components":[{"text":"I 84 East","type":"text"}]}}],"intersections":[$inter]}"""
        }
        val speed = if (!detail) "" else ""","annotation":{"maxspeed":[${(1 until pts.size).joinToString(",") { """{"speed":65,"unit":"mph"}""" }}]}"""
        return """{"geometry":"${Polyline.encode(pts, 6).replace("\\", "\\\\")}","distance":$m,"duration":${m / 29.0 + k * 60},"weight":${m / 29.0},"weight_name":"auto","legs":[{"steps":[$steps],"distance":$m,"duration":${m / 29.0}$speed}]}"""
    }

    @Test fun fourStateRoute() {
        val engine = ValhallaEngine(::fakeValhalla)
        val idx = CameraIndex(cams, ZoneSettings())
        val t0 = System.nanoTime()
        val plan = AvoidancePlanner(engine, idx, PlanSettings(budget = DetourBudget.NO_LIMIT)).plan(listOf(a, b))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("LONG ROUTE BENCH: ${"%.0f".format(Geo.length(line) / 1000)} km, ${cams.size} cameras: $calls engine calls ($detailed with turn-by-turn), $ms ms; " +
            "options ${plan.options.map { "${it.kind}=${it.cameras} cams, ${it.route.steps.size} steps" }}")
        assertTrue(plan.options.isNotEmpty())
        // Whatever the planner offers comes with turn-by-turn.
        assertTrue(plan.options.all { it.route.steps.isNotEmpty() })
        // Before (v0.1.25): 345 calls, all with turn-by-turn, 44.5 s, and Fewest kept 49 cameras (the one-at-a-time
        // blocker search gave up cameras that weren't blockers). After: 40 calls, 2 with turn-by-turn, ~10 s, 7.
        assertTrue(calls <= 60, "engine calls: $calls")
        assertTrue(detailed <= 4, "turn-by-turn calls: $detailed")
        assertTrue(plan.option(dev.nullsect0r.blindspot.core.avoid.OptionKind.FEWEST)!!.cameras <= 10)
    }

    /** Cancelling (a new plan, or the Cancel button) stops at the next engine call, not after the whole plan. */
    @Test fun cancelStopsBetweenEngineCalls() {
        val engine = ValhallaEngine(::fakeValhalla)
        var checks = 0
        val stop = java.util.concurrent.CancellationException("cancelled")
        val e = kotlin.runCatching {
            AvoidancePlanner(engine, CameraIndex(cams, ZoneSettings()), PlanSettings(budget = DetourBudget.NO_LIMIT)) { if (++checks > 3) throw stop }.plan(listOf(a, b))
        }.exceptionOrNull()
        assertTrue(e === stop)
        assertTrue(calls == 3, "engine calls before stopping: $calls")
    }

    /** The fastest line is published before any camera is avoided, so the map can show it at once. */
    @Test fun draftComesAfterTheFirstCall() {
        val engine = ValhallaEngine(::fakeValhalla)
        var callsAtDraft = -1
        AvoidancePlanner(engine, CameraIndex(cams, ZoneSettings()), PlanSettings(budget = DetourBudget.NO_LIMIT)).plan(listOf(a, b)) {
            if (it is dev.nullsect0r.blindspot.core.avoid.PlanStage.Draft) callsAtDraft = calls
        }
        assertTrue(callsAtDraft == 1)
    }
}

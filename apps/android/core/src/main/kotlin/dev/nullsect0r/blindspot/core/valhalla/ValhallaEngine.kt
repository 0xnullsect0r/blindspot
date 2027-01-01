package dev.nullsect0r.blindspot.core.valhalla

import dev.nullsect0r.blindspot.core.avoid.NoRouteException
import dev.nullsect0r.blindspot.core.avoid.NoRouteReason
import dev.nullsect0r.blindspot.core.avoid.RoadClass
import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.avoid.RouteRequest
import dev.nullsect0r.blindspot.core.avoid.RoutingEngine
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.core.avoid.Voice
import dev.nullsect0r.blindspot.core.avoid.Lane
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.Polyline
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** An error the Valhalla actor reported: `{"code": n, "message": "..."}` or an HTTP error body. */
class ValhallaCallException(val code: Int, message: String) : Exception(message)

/**
 * Valhalla's JSON API, independent of how it is reached: on the phone [call] is valhalla-mobile's
 * `routeRaw` / `traceAttributesRaw` / `matrixRaw`; in tests it is HTTP to a local Valhalla
 * serving the same tiles. Routes come back in OSRM format (what Ferrostar navigates on).
 */
class ValhallaEngine(
    private val call: (action: String, body: String) -> String,
    var units: Units = Units.MILES,
    var language: String = "en-US",
) : RoutingEngine {
    enum class Units(val wire: String) { MILES("miles"), KILOMETERS("kilometers") }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun requestJson(req: RouteRequest): String = buildJsonObject {
        putJsonArray("locations") {
            req.locations.forEachIndexed { i, p ->
                addJsonObject {
                    put("lat", p.lat); put("lon", p.lon)
                    val end = i == 0 || i == req.locations.lastIndex
                    put("type", if (end) "break" else "through")
                    if (i == 0 && req.headingDeg != null) { put("heading", req.headingDeg.toInt()); put("heading_tolerance", 45) }
                }
            }
        }
        put("costing", "auto")
        putJsonObject("costing_options") {
            putJsonObject("auto") {
                if (req.avoidMinorRoads) {
                    put("service_penalty", 30); put("service_factor", 1.5); put("use_tracks", 0.0)
                }
            }
        }
        if (req.exclude.isNotEmpty()) putJsonArray("exclude_polygons") {
            req.exclude.forEach { ring -> addJsonArray { ring.forEach { p -> addJsonArray { add(p.lon); add(p.lat) } } } }
        }
        if (req.alternates > 0) put("alternates", req.alternates)
        put("format", "osrm")
        put("shape_format", "polyline6")
        put("units", units.wire)
        if (!req.detail) {
            // Shape, time and distance only: no maneuvers, narrative or attributes (steps come back empty).
            put("directions_type", "none")
            return@buildJsonObject
        }
        put("banner_instructions", true)
        put("voice_instructions", true)
        put("language", language)
        putJsonObject("filters") {
            putJsonArray("attributes") { add("shape_attributes.speed"); add("shape_attributes.speed_limit") }
            put("action", "include")
        }
    }.toString()

    override fun route(req: RouteRequest): List<Route>? {
        val body = try {
            call("route", requestJson(req))
        } catch (e: ValhallaCallException) {
            when (e.code) {
                442, 443 -> return null // No path / no route through the exclusions
                170, 171, 172 -> throw NoRouteException(NoRouteReason.MISSING_PACK, e.message ?: "No road data here", e.code)
                else -> throw NoRouteException(NoRouteReason.ENGINE, "The routing engine couldn't plan this (error ${e.code}). Try again, or move the start or destination slightly.", e.code)
            }
        }
        return parseOsrm(body)
    }

    fun parseOsrm(body: String): List<Route>? {
        val root = json.parseToJsonElement(body).jsonObject
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        if (code != null && code != "Ok") return null
        val routes = root["routes"] as? JsonArray ?: return null
        return routes.map { r ->
            val o = r.jsonObject
            val pts = Polyline.decode(o["geometry"]!!.jsonPrimitive.content, 6)
            val steps = ArrayList<Step>()
            val maxspeed = ArrayList<Double?>()
            var cursor = 0
            for (leg in o["legs"]?.jsonArray ?: JsonArray(emptyList())) {
                val lo = leg.jsonObject
                for (st in lo["steps"]?.jsonArray ?: JsonArray(emptyList())) {
                    val so = st.jsonObject
                    val m = so["maneuver"]!!.jsonObject
                    val loc = m["location"]?.jsonArray?.let { LatLon(it[1].jsonPrimitive.content.toDouble(), it[0].jsonPrimitive.content.toDouble()) }
                    if (loc != null) cursor = nearestIndex(pts, loc, cursor)
                    steps += Step(
                        instruction = m.s("instruction") ?: "",
                        type = m.s("type") ?: "",
                        modifier = m.s("modifier"),
                        name = so.s("name"),
                        ref = so.s("ref"),
                        distanceM = so.d("distance") ?: 0.0,
                        durationS = so.d("duration") ?: 0.0,
                        shapeIndex = cursor,
                        exit = m["exit"]?.jsonPrimitive?.intOrNull,
                        voice = (so["voiceInstructions"] as? JsonArray)?.mapNotNull { v ->
                            val vo = v as? JsonObject ?: return@mapNotNull null
                            Voice(vo.d("distanceAlongGeometry") ?: 0.0, vo.s("announcement") ?: return@mapNotNull null)
                        } ?: emptyList(),
                        banner = (so["bannerInstructions"] as? JsonArray)?.firstOrNull()?.jsonObject
                            ?.get("primary")?.jsonObject?.s("text"),
                        lanes = (so["intersections"] as? JsonArray)?.firstOrNull()?.jsonObject?.get("lanes")?.let { ls ->
                            (ls as? JsonArray)?.mapNotNull { l ->
                                val lo2 = l as? JsonObject ?: return@mapNotNull null
                                Lane(
                                    (lo2["indications"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
                                    (lo2["valid"] as? JsonPrimitive)?.contentOrNull == "true",
                                    (lo2["active"] as? JsonPrimitive)?.contentOrNull == "true",
                                )
                            }
                        } ?: emptyList(),
                        bearingAfter = m.d("bearing_after"),
                    )
                }
                (lo["annotation"] as? JsonObject)?.get("maxspeed")?.jsonArray?.forEach { ms ->
                    val mo = ms as? JsonObject
                    val sp = mo?.d("speed")
                    maxspeed += when {
                        sp == null -> null
                        mo.s("unit") == "mph" -> sp * 1.609344
                        else -> sp
                    }
                }
            }
            val single = buildJsonObject {
                put("code", "Ok")
                put("routes", JsonArray(listOf(r)))
                root["waypoints"]?.let { put("waypoints", it) }
            }.toString()
            Route(
                points = pts,
                durationS = o.d("duration") ?: 0.0,
                distanceM = o.d("distance") ?: Geo.length(pts),
                steps = steps,
                maxSpeedKmh = maxspeed.takeIf { it.size == pts.size - 1 },
                raw = single,
            )
        }
    }

    private fun nearestIndex(pts: List<LatLon>, p: LatLon, from: Int): Int {
        var best = from; var bd = Double.MAX_VALUE
        val end = minOf(pts.size, from + 5000)
        for (i in from until end) {
            val d = Geo.distance(pts[i], p)
            if (d < bd) { bd = d; best = i; if (d < 0.5) break }
        }
        return best
    }

    override fun roadClasses(route: Route): List<RoadClass?>? {
        val body = buildJsonObject {
            put("encoded_polyline", Polyline.encode(route.points, 6))
            put("shape_match", "edge_walk")
            put("costing", "auto")
            putJsonObject("filters") {
                putJsonArray("attributes") { add("edge.road_class"); add("edge.begin_shape_index"); add("edge.end_shape_index") }
                put("action", "include")
            }
        }.toString()
        val res = runCatching { call("trace_attributes", body) }.getOrNull() ?: return null
        val edges = runCatching { json.parseToJsonElement(res).jsonObject["edges"]!!.jsonArray }.getOrNull() ?: return null
        val out = arrayOfNulls<RoadClass>(maxOf(0, route.points.size - 1))
        for (e in edges) {
            val eo = e.jsonObject
            val rc = RoadClass.parse(eo.s("road_class"))
            val b = eo["begin_shape_index"]?.jsonPrimitive?.intOrNull ?: continue
            val en = eo["end_shape_index"]?.jsonPrimitive?.intOrNull ?: continue
            for (i in b until minOf(en, out.size)) out[i] = rc
        }
        return out.toList()
    }

    override fun matrix(points: List<LatLon>): Array<DoubleArray>? {
        val body = buildJsonObject {
            val locs = JsonArray(points.map { buildJsonObject { put("lat", it.lat); put("lon", it.lon) } })
            put("sources", locs); put("targets", locs); put("costing", "auto")
        }.toString()
        val res = runCatching { call("sources_to_targets", body) }.getOrNull() ?: return null
        return runCatching {
            val rows = json.parseToJsonElement(res).jsonObject["sources_to_targets"]!!.jsonArray
            Array(rows.size) { i ->
                val row = rows[i].jsonArray
                DoubleArray(row.size) { j -> row[j].jsonObject.d("time") ?: Double.MAX_VALUE }
            }
        }.getOrNull()
    }

    companion object {
        /**
         * Joins per-leg OSRM routes (each a one-route response from [parseOsrm]'s `raw`) into one
         * response whose route has every leg, for navigating a multi-stop plan.
         */
        fun combineOsrm(raws: List<String>): String {
            val j = Json { ignoreUnknownKeys = true }
            if (raws.size == 1) return raws[0]
            val routes = raws.map { j.parseToJsonElement(it).jsonObject["routes"]!!.jsonArray[0].jsonObject }
            val pts = ArrayList<LatLon>()
            routes.forEachIndexed { i, r ->
                val p = Polyline.decode(r["geometry"]!!.jsonPrimitive.content, 6)
                pts.addAll(if (i == 0) p else p.drop(1))
            }
            val waypoints = ArrayList<kotlinx.serialization.json.JsonElement>()
            raws.forEachIndexed { i, raw ->
                val w = j.parseToJsonElement(raw).jsonObject["waypoints"]?.jsonArray ?: return@forEachIndexed
                waypoints.addAll(if (i == 0) w else w.drop(1))
            }
            val route = buildJsonObject {
                put("geometry", Polyline.encode(pts, 6))
                put("distance", routes.sumOf { it.d("distance") ?: 0.0 })
                put("duration", routes.sumOf { it.d("duration") ?: 0.0 })
                put("weight", routes.sumOf { it.d("weight") ?: 0.0 })
                put("weight_name", routes[0].s("weight_name") ?: "auto")
                put("legs", JsonArray(routes.flatMap { it["legs"]!!.jsonArray }))
            }
            return buildJsonObject {
                put("code", "Ok")
                put("routes", JsonArray(listOf(route)))
                if (waypoints.isNotEmpty()) put("waypoints", JsonArray(waypoints))
            }.toString()
        }

        private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
        private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
    }
}

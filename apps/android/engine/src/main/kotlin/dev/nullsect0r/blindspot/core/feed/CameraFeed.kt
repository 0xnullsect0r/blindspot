package dev.nullsect0r.blindspot.core.feed

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class FeedResult(val cameras: List<Camera>, val skipped: Int)

data class CameraDelta(
    val region: String?,
    val baseBuild: String?,
    val generated: String?,
    val added: List<Camera>,
    val removed: List<String>,
)

/** docs/spec/camera-feed.md: read and write `cameras.geojson`, deltas and directions. */
object CameraFeed {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): FeedResult {
        val root = json.parseToJsonElement(text).jsonObject
        val feats = root["features"] as? JsonArray ?: return FeedResult(emptyList(), 0)
        return parseFeatures(feats)
    }

    private fun parseFeatures(feats: JsonArray): FeedResult {
        val out = ArrayList<Camera>(feats.size)
        var skipped = 0
        for (f in feats) {
            val c = runCatching { feature(f.jsonObject) }.getOrNull()
            if (c == null) skipped++ else out += c
        }
        return FeedResult(out, skipped)
    }

    fun parseDelta(text: String): CameraDelta {
        val o = json.parseToJsonElement(text).jsonObject
        require(o.str("schema")?.startsWith("blindspot-cameras-delta/") != false) { "Not a camera delta" }
        val added = (o["added"] as? JsonArray)?.let { parseFeatures(it).cameras } ?: emptyList()
        val removed = (o["removed"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
        return CameraDelta(o.str("region"), o.str("base_build"), o.str("generated"), added, removed)
    }

    /** Applies a delta (added replaces by id) to a pack's cameras. */
    fun apply(base: List<Camera>, d: CameraDelta): List<Camera> {
        val gone = d.removed.toHashSet() + d.added.map { it.id }
        return base.filter { it.id !in gone } + d.added
    }

    private fun feature(f: JsonObject): Camera? {
        val geom = f["geometry"]?.jsonObject ?: return null
        if (geom.str("type") != "Point") return null
        val c = geom["coordinates"]!!.jsonArray
        val lon = c[0].jsonPrimitive.doubleOrNull ?: return null
        val lat = c[1].jsonPrimitive.doubleOrNull ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val p = f["properties"]?.jsonObject ?: JsonObject(emptyMap())
        val id = p.str("id") ?: f.str("id") ?: return null
        val source = CameraSource.parse(p.str("source"), id) ?: return null
        val dirs = when (val d = p["directions"]) {
            is JsonArray -> d.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }.map(Geo::norm360)
            is JsonPrimitive -> parseDirections(d.contentOrNull)
            else -> emptyList()
        }
        return Camera(
            id = id, pos = LatLon(lat, lon), directions = dirs,
            fovDeg = p.num("fov")?.takeIf { it > 0 } ?: Camera.DEFAULT_FOV,
            brand = p.str("brand"), operator = p.str("operator"), model = p.str("model"),
            zone = p.str("zone"), mount = p.str("mount"), ref = p.str("ref"), startDate = p.str("start_date"),
            source = source,
            confidence = p.num("confidence")?.coerceIn(0.0, 1.0) ?: Camera.defaultConfidence(source),
            lastSeen = p.str("last_seen"),
            verified = (p["verified"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    /**
     * OSM `direction` / `camera:direction` values: `90`, `0;180`, `NE`, `45-135` (a range, its middle).
     * Unknown parts are dropped.
     */
    fun parseDirections(raw: String?): List<Double> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';', ',').mapNotNull { part ->
            val s = part.trim().uppercase()
            if (s.isEmpty()) return@mapNotNull null
            CARDINALS[s]?.let { return@mapNotNull it }
            val range = Regex("""^(-?\d+(?:\.\d+)?)\s*-\s*(\d+(?:\.\d+)?)$""").find(s)
            if (range != null) {
                val a = range.groupValues[1].toDouble(); val b = range.groupValues[2].toDouble()
                var span = Geo.norm360(b - a)
                return@mapNotNull Geo.norm360(a + span / 2)
            }
            s.toDoubleOrNull()?.let(Geo::norm360)
        }.distinct()
    }

    private val CARDINALS = mapOf(
        "N" to 0.0, "NNE" to 22.5, "NE" to 45.0, "ENE" to 67.5, "E" to 90.0, "ESE" to 112.5, "SE" to 135.0, "SSE" to 157.5,
        "S" to 180.0, "SSW" to 202.5, "SW" to 225.0, "WSW" to 247.5, "W" to 270.0, "WNW" to 292.5, "NW" to 315.0, "NNW" to 337.5,
    )

    fun toFeature(c: Camera): JsonObject = buildJsonObject {
        put("type", "Feature")
        putJsonObject("geometry") {
            put("type", "Point")
            putJsonArray("coordinates") { add(JsonPrimitive(c.lon)); add(JsonPrimitive(c.lat)) }
        }
        putJsonObject("properties") {
            put("id", c.id)
            if (c.directions.isNotEmpty()) putJsonArray("directions") { c.directions.forEach { add(JsonPrimitive(it)) } }
            put("fov", c.fovDeg)
            c.brand?.let { put("brand", it) }
            c.operator?.let { put("operator", it) }
            c.model?.let { put("model", it) }
            c.zone?.let { put("zone", it) }
            c.mount?.let { put("mount", it) }
            c.ref?.let { put("ref", it) }
            c.startDate?.let { put("start_date", it) }
            put("source", c.source.wire)
            put("confidence", c.confidence)
            c.lastSeen?.let { put("last_seen", it) }
            put("verified", c.verified)
        }
    }

    fun write(cameras: List<Camera>, generated: String? = null): String = buildJsonObject {
        put("type", "FeatureCollection")
        put("schema", "blindspot-cameras/1")
        generated?.let { put("generated", it) }
        put("features", buildJsonArray { cameras.forEach { add(toFeature(it)) } })
    }.toString()

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    @Suppress("unused") private fun JsonElement.asObj() = this as? JsonObject
}

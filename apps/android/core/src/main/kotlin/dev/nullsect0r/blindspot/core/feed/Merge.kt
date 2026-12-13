package dev.nullsect0r.blindspot.core.feed

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource

/**
 * The merge rule (camera-feed.md): cameras from different sources within 20 m whose directions
 * agree within 30° (or either has none) are one camera. OSM wins on position and fields,
 * directions are unioned, confidence is the maximum, every source id is kept. Two cameras from
 * the same source are never merged.
 */
object Merge {
    const val RADIUS_M = 20.0
    const val ANGLE_DEG = 30.0

    private fun rank(s: CameraSource) = when (s) { CameraSource.OSM -> 0; CameraSource.GHOSTKIT -> 1; CameraSource.USER -> 2 }

    fun merge(vararg layers: List<Camera>): List<Camera> {
        val all = layers.flatMap { it }.sortedBy { rank(it.source) }
        val merged = ArrayList<Camera>()
        // Grid of ~0.0005° cells (about 55 m north-south): ±2 columns keep 20 m covered up to Alaska.
        val grid = HashMap<Long, MutableList<Int>>()
        fun key(x: Int, y: Int) = (x.toLong() shl 32) or (y.toLong() and 0xffffffffL)
        for (c in all) {
            val cx = Math.floor(c.lon / CELL).toInt(); val cy = Math.floor(c.lat / CELL).toInt()
            // The nearest matching camera wins.
            var target = -1; var best = Double.MAX_VALUE
            for (dx in -2..2) for (dy in -1..1) {
                for (i in grid[key(cx + dx, cy + dy)] ?: continue) {
                    if (!matches(merged[i], c)) continue
                    val d = Geo.distance(merged[i].pos, c.pos)
                    if (d < best) { best = d; target = i }
                }
            }
            if (target < 0) {
                merged += c
                grid.getOrPut(key(cx, cy)) { ArrayList(2) } += merged.lastIndex
            } else {
                merged[target] = combine(merged[target], c)
            }
        }
        return merged
    }

    private const val CELL = 0.0005

    fun matches(a: Camera, b: Camera): Boolean {
        if (b.source in a.sources) return false
        if (Geo.distance(a.pos, b.pos) > RADIUS_M) return false
        if (a.directions.isEmpty() || b.directions.isEmpty()) return true
        return a.directions.any { x -> b.directions.any { y -> Geo.angleDiff(x, y) <= ANGLE_DEG } }
    }

    private fun combine(a: Camera, b: Camera): Camera {
        val dirs = (a.directions + b.directions.filter { d -> a.directions.none { Geo.angleDiff(it, d) <= ANGLE_DEG } })
        return a.copy(
            directions = dirs,
            brand = a.brand ?: b.brand, operator = a.operator ?: b.operator, model = a.model ?: b.model,
            zone = a.zone ?: b.zone, mount = a.mount ?: b.mount, ref = a.ref ?: b.ref, startDate = a.startDate ?: b.startDate,
            confidence = maxOf(a.confidence, b.confidence),
            lastSeen = listOfNotNull(a.lastSeen, b.lastSeen).maxOrNull(),
            verified = a.verified || b.verified,
            ids = a.ids + b.ids,
            sources = a.sources + b.sources,
        )
    }
}

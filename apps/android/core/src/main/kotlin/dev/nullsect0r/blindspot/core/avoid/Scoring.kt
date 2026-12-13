package dev.nullsect0r.blindspot.core.avoid

import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.LocalFrame
import dev.nullsect0r.blindspot.core.geo.Planar

/** FlockHopper's bands: 0 Low, 1–2 Medium, 3–5 High, 6+ Extreme. */
enum class Exposure(val label: String) {
    LOW("Low"), MEDIUM("Medium"), HIGH("High"), EXTREME("Extreme");

    companion object {
        fun of(cameras: Int) = when {
            cameras <= 0 -> LOW
            cameras <= 2 -> MEDIUM
            cameras <= 5 -> HIGH
            else -> EXTREME
        }
    }
}

object Scoring {
    const val PROXIMITY_M = 150.0
    const val PROXIMITY_WEIGHT = 800.0

    /** FlockHopper's proximity-weighted penalty: Σ 800 × (1 − d/150 m) over cameras within 150 m of the route. */
    fun proximityPenalty(points: List<LatLon>, index: CameraIndex): Double {
        if (points.size < 2) return 0.0
        val near = HashMap<String, Double>()
        for (i in 0 until points.size - 1) {
            val a = points[i]; val b = points[i + 1]
            for (c in index.camerasIn(BBox.of(listOf(a, b)).expand(PROXIMITY_M))) {
                val f = LocalFrame(c.pos)
                val (d, _) = Planar.pointSegDistance(0.0, 0.0, f.x(a), f.y(a), f.x(b), f.y(b))
                if (d < PROXIMITY_M) near.merge(c.id, d, ::minOf)
            }
        }
        return near.values.sumOf { PROXIMITY_WEIGHT * (1 - it / PROXIMITY_M) }
    }
}

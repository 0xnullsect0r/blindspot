package dev.nullsect0r.blindspot.core.nav

import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.core.geo.CameraHit
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.LocalFrame
import dev.nullsect0r.blindspot.core.geo.Planar

/** One location fix. */
data class Fix(
    val pos: LatLon,
    val timeMs: Long,
    val accuracyM: Double = 5.0,
    val speedMps: Double? = null,
    val bearingDeg: Double? = null,
)

/** What the driver needs right now. */
data class NavProgress(
    val snapped: LatLon,
    val alongM: Double,
    val stepIndex: Int,
    val step: Step,
    val next: Step?,
    val afterNext: Step?,
    /** Metres to the maneuver that ends the current step. */
    val toManeuverM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
    val speedLimitKmh: Double?,
    /** Cameras ahead on the route, nearest first, with distance to their zone. */
    val camerasAhead: List<Pair<CameraHit, Double>>,
    /** A prompt to speak now, once. */
    val speak: String?,
)

/**
 * Follows a [Route] from location fixes: snaps to the line (only forward, never backwards more
 * than a little, so loops and overpasses don't confuse it), advances steps, fires each voice
 * prompt once, and reports off-route after a few consecutive fixes far from the line. Pure
 * Kotlin so whole drives can be replayed in tests (docs/spec/navigation.md).
 */
class Navigator(
    val route: Route,
    private val cameraHits: List<CameraHit> = emptyList(),
    private val offRouteM: Double = 30.0,
    private val offRouteFixes: Int = 3,
    private val arriveM: Double = 25.0,
) {
    private val pts = route.points
    private val cum = DoubleArray(pts.size).also { for (i in 1 until pts.size) it[i] = it[i - 1] + Geo.distance(pts[i - 1], pts[i]) }
    val totalM = cum.last()
    private val stepStartM = route.steps.map { cum[it.shapeIndex.coerceIn(0, pts.lastIndex)] }
    private var seg = 0
    private var along = 0.0
    private var farCount = 0
    private val spoken = HashSet<Pair<Int, Int>>()
    private var arrived = false

    fun update(fix: Fix): NavProgress {
        // Search a window ahead of the last snapped segment (and a little behind).
        var bestSeg = seg; var bestD = Double.MAX_VALUE; var bestT = 0.0
        val from = maxOf(0, seg - 3)
        val to = minOf(pts.size - 2, seg + 400)
        for (i in from..to) {
            val f = LocalFrame(pts[i])
            val (d, t) = Planar.pointSegDistance(f.x(fix.pos), f.y(fix.pos), 0.0, 0.0, f.x(pts[i + 1]), f.y(pts[i + 1]))
            // Prefer segments whose direction matches the heading when moving.
            val penalty = fix.bearingDeg?.takeIf { (fix.speedMps ?: 0.0) > 3 }?.let {
                if (Geo.angleDiff(it, Geo.bearing(pts[i], pts[i + 1])) > 100) 30.0 else 0.0
            } ?: 0.0
            if (d + penalty < bestD) { bestD = d + penalty; bestSeg = i; bestT = t }
        }
        val dist = bestD
        val newAlong = cum[bestSeg] + bestT * (cum[bestSeg + 1] - cum[bestSeg])
        // A parallel street one block away (~80 m) must count as off the route.
        val tolerance = offRouteM + fix.accuracyM.coerceIn(0.0, 20.0)
        if (dist > tolerance) farCount++ else {
            farCount = 0
            seg = bestSeg
            along = maxOf(along - 30, newAlong).coerceAtMost(totalM)
            if (newAlong >= along) along = newAlong
        }
        val off = farCount >= offRouteFixes
        if (!off && totalM - along <= arriveM) arrived = true

        val stepIdx = if (arrived) route.steps.lastIndex.coerceAtLeast(0) else stepIndexAt(along)
        val step = route.steps.getOrNull(stepIdx) ?: Step("", "depart", null, null, null, totalM, route.durationS, 0)
        val stepEnd = stepStartM.getOrNull(stepIdx + 1) ?: totalM
        val toManeuver = (stepEnd - along).coerceAtLeast(0.0)
        var speak: String? = null
        if (!off) {
            // The voice prompt whose trigger distance we've just passed (the closest-to-the-turn one wins).
            step.voice.withIndex().filter { (_, v) -> toManeuver <= v.beforeEndM + 5 }.minByOrNull { it.value.beforeEndM }?.let { (vi, v) ->
                if (spoken.add(stepIdx to vi)) {
                    // Mark every earlier (longer-distance) prompt of this step as spoken too.
                    step.voice.withIndex().filter { it.value.beforeEndM > v.beforeEndM }.forEach { spoken += stepIdx to it.index }
                    speak = v.text
                }
            }
        }
        val frac = if (totalM > 0) (along / totalM).coerceIn(0.0, 1.0) else 1.0
        val limit = route.maxSpeedKmh?.getOrNull(seg)
        val ahead = cameraHits.map { it to (it.alongM - along) }.filter { it.second > -30 }.sortedBy { it.second }
        return NavProgress(
            snapped = interpolate(seg, bestT.takeIf { !off } ?: 0.0),
            alongM = along, stepIndex = stepIdx, step = step,
            next = route.steps.getOrNull(stepIdx + 1), afterNext = route.steps.getOrNull(stepIdx + 2),
            toManeuverM = toManeuver, remainingM = (totalM - along).coerceAtLeast(0.0),
            remainingS = route.durationS * (1 - frac),
            offRoute = off, arrived = arrived, speedLimitKmh = limit, camerasAhead = ahead, speak = speak,
        )
    }

    private fun interpolate(i: Int, t: Double): LatLon {
        val a = pts[i]; val b = pts[minOf(i + 1, pts.lastIndex)]
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    private fun stepIndexAt(m: Double): Int {
        var idx = 0
        for (i in stepStartM.indices) if (stepStartM[i] <= m + 1) idx = i else break
        return idx
    }
}

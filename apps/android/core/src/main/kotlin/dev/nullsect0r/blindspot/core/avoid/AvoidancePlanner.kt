package dev.nullsect0r.blindspot.core.avoid

import dev.nullsect0r.blindspot.core.geo.CameraHit
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine

/** How much longer than Fastest a camera-avoiding route may be. Both limits apply; null = no limit. */
data class DetourBudget(val maxExtraPct: Double? = 30.0, val maxExtraS: Double? = 20 * 60.0) {
    val unlimited get() = maxExtraPct == null && maxExtraS == null

    fun fits(fastestS: Double, candidateS: Double): Boolean {
        val extra = candidateS - fastestS
        if (extra <= 0) return true
        if (maxExtraPct != null && extra > fastestS * maxExtraPct / 100) return false
        if (maxExtraS != null && extra > maxExtraS) return false
        return true
    }

    companion object { val NO_LIMIT = DetourBudget(null, null) }
}

data class PlanSettings(
    val budget: DetourBudget = DetourBudget(),
    val avoidMinorRoads: Boolean = true,
    val maxRounds: Int = 8,
    val nudgeDistancesM: List<Double> = listOf(300.0, 500.0, 800.0),
    val maxNudges: Int = 15,
    /** Balanced's price of one camera, in seconds. */
    val cameraCostS: Double = 120.0,
)

enum class OptionKind { FASTEST, FEWEST, BALANCED }

enum class UnavoidableReason { AT_START, AT_DESTINATION, NO_WAY_AROUND, OVER_BUDGET }

data class Unavoidable(val camera: Camera, val reason: UnavoidableReason)

data class RouteOption(
    val kind: OptionKind,
    val route: Route,
    /** Cameras whose zone the route crosses, in route order. */
    val hits: List<CameraHit>,
    val exposure: Exposure,
    val proximityPenalty: Double,
    val extraS: Double,
    val extraPct: Double,
    val withinBudget: Boolean,
    /** Per-leg engine responses (OSRM), joined for navigation. */
    val legRaws: List<String>,
) {
    val cameras get() = hits.size
    fun navigationJson(): String = ValhallaEngine.combineOsrm(legRaws)
}

data class Plan(
    val options: List<RouteOption>,
    val selected: OptionKind,
    val unavoidable: List<Unavoidable>,
    /** Fewest cameras was over the detour budget; this is how much longer it was. */
    val fewestOverBudgetS: Double?,
    val elapsedMs: Long,
) {
    fun option(k: OptionKind) = options.firstOrNull { it.kind == k }
    val chosen get() = option(selected) ?: options.first()
}

sealed interface PlanStage {
    data object FindingFastest : PlanStage
    data class Avoiding(val cameras: Int) : PlanStage
    data class Nudging(val attempt: Int) : PlanStage
    data object CheckingDetour : PlanStage
    data class Leg(val index: Int, val of: Int) : PlanStage
}

/**
 * PLAN §4, the lazy-exclusion loop. Valhalla only ever sees the zones of cameras a candidate
 * route actually crosses, so a state with thousands of cameras costs a handful of polygons.
 *
 * 1. Fastest, no exclusions. 2. Find crossed zones. 3. Exclude them, route again, until clean,
 * 8 rounds, or no change. 4. Nudge through sideways waypoints. 5. No route → the camera nearest
 * an end is unavoidable. 6. Over the detour budget → re-admit cameras by road class (motorway
 * and trunk first). 7. Return Fastest, Fewest cameras and Balanced.
 */
class AvoidancePlanner(
    private val engine: RoutingEngine,
    private val index: CameraIndex,
    private val settings: PlanSettings = PlanSettings(),
) {
    private companion object { const val MAX_BLOCKER_TRIES = 6 }

    private class LegPlan(
        val fastest: Route,
        val fewest: Route,
        val balanced: Route,
        val unavoidable: Map<String, Unavoidable>,
        val fewestOverBudgetS: Double?,
    )

    fun plan(stops: List<LatLon>, headingDeg: Double? = null, progress: (PlanStage) -> Unit = {}): Plan {
        require(stops.size >= 2) { "A plan needs a start and a destination" }
        val t0 = System.nanoTime()
        val legs = (0 until stops.size - 1).map { i ->
            if (stops.size > 2) progress(PlanStage.Leg(i, stops.size - 1))
            planLeg(stops[i], stops[i + 1], if (i == 0) headingDeg else null, progress)
        }
        val unavoidable = LinkedHashMap<String, Unavoidable>()
        legs.forEach { unavoidable.putAll(it.unavoidable) }

        fun join(pick: (LegPlan) -> Route): Route {
            val rs = legs.map(pick)
            if (rs.size == 1) return rs[0]
            val pts = ArrayList<LatLon>()
            val steps = ArrayList<Step>()
            val speeds = ArrayList<Double?>()
            var speedsOk = true
            rs.forEachIndexed { i, r ->
                val offset = if (pts.isEmpty()) 0 else pts.size - 1
                pts.addAll(if (i == 0) r.points else r.points.drop(1))
                r.steps.forEach { steps += it.copy(shapeIndex = it.shapeIndex + offset) }
                if (r.maxSpeedKmh == null) speedsOk = false else speeds.addAll(r.maxSpeedKmh)
            }
            return Route(pts, rs.sumOf { it.durationS }, rs.sumOf { it.distanceM }, steps, speeds.takeIf { speedsOk }, null)
        }

        val fastestRoute = join { it.fastest }
        fun option(kind: OptionKind, pick: (LegPlan) -> Route): RouteOption {
            val r = join(pick)
            val hits = index.hits(r.points)
            val extra = r.durationS - fastestRoute.durationS
            return RouteOption(
                kind, r, hits, Exposure.of(hits.size), Scoring.proximityPenalty(r.points, index),
                extraS = extra, extraPct = if (fastestRoute.durationS > 0) 100 * extra / fastestRoute.durationS else 0.0,
                withinBudget = settings.budget.fits(fastestRoute.durationS, r.durationS),
                legRaws = legs.map(pick).mapNotNull { it.raw },
            )
        }
        val fastest = option(OptionKind.FASTEST) { it.fastest }
        val fewest = option(OptionKind.FEWEST) { it.fewest }
        val balanced = option(OptionKind.BALANCED) { it.balanced }

        val options = ArrayList<RouteOption>()
        options += fastest
        if (!fewest.route.sameAs(fastest.route)) options += fewest
        if (!balanced.route.sameAs(fastest.route) && !balanced.route.sameAs(fewest.route)) options += balanced

        val hasFewest = options.any { it.kind == OptionKind.FEWEST }
        val hasBalanced = options.any { it.kind == OptionKind.BALANCED }
        val selected = when {
            hasFewest && fewest.withinBudget -> OptionKind.FEWEST
            hasBalanced -> OptionKind.BALANCED
            hasFewest && settings.budget.unlimited -> OptionKind.FEWEST
            else -> OptionKind.FASTEST
        }
        val over = legs.mapNotNull { it.fewestOverBudgetS }.takeIf { it.isNotEmpty() }?.sum()
            ?: if (hasFewest && !fewest.withinBudget) fewest.extraS else null
        return Plan(options, selected, unavoidable.values.toList(), over, (System.nanoTime() - t0) / 1_000_000)
    }

    private fun planLeg(a: LatLon, b: LatLon, heading: Double?, progress: (PlanStage) -> Unit): LegPlan {
        progress(PlanStage.FindingFastest)
        val first = engine.route(RouteRequest(listOf(a, b), alternates = 2, avoidMinorRoads = settings.avoidMinorRoads, headingDeg = heading))
            ?: throw NoRouteException(NoRouteReason.NO_ROAD, "No road connects these places")
        // Valhalla lists its lowest-cost route first, which isn't always the quickest: "Fastest" is the quickest
        // (else an alternate could make Balanced faster than Fastest).
        val fastest = first.minBy { it.durationS }
        val alternates = first.filter { it !== fastest }

        val unavoidable = LinkedHashMap<String, Unavoidable>()
        index.zonesContaining(a).forEach { unavoidable.putIfAbsent(it.camera.id, Unavoidable(it.camera, UnavoidableReason.AT_START)) }
        index.zonesContaining(b).forEach { unavoidable.putIfAbsent(it.camera.id, Unavoidable(it.camera, UnavoidableReason.AT_DESTINATION)) }

        fun avoidable(r: Route) = index.hits(r.points).filter { it.camera.id !in unavoidable }
        val excluded = LinkedHashMap<String, Camera>()
        fun rings(cams: Collection<Camera>) = cams.flatMap { c -> index.zonesOf(c).map { it.closedRing() } }
        fun routeAvoiding(cams: Collection<Camera>, via: List<LatLon> = emptyList()): Route? =
            engine.route(RouteRequest(listOf(a) + via + b, exclude = rings(cams), avoidMinorRoads = settings.avoidMinorRoads, headingDeg = heading))?.firstOrNull()

        // Steps 2–5: exclude crossed zones until the route is clean.
        var current = fastest
        for (round in 1..settings.maxRounds) {
            val hits = avoidable(current)
            if (hits.isEmpty()) break
            val fresh = hits.map { it.camera }.filter { it.id !in excluded }
            if (fresh.isEmpty()) break
            fresh.forEach { excluded[it.id] = it }
            progress(PlanStage.Avoiding(excluded.size))
            var r = routeAvoiding(excluded.values)
            while (r == null && excluded.isNotEmpty()) {
                // No way through. Find the blocker (a camera at a start or destination, on the only
                // bridge): try re-admitting one camera at a time, nearest an end first; if no single
                // one opens a route, give up the one nearest an end and try again.
                val byEnd = excluded.values.sortedBy { minOf(Geo.distance(it.pos, a), Geo.distance(it.pos, b)) }
                var culprit = byEnd.first()
                for (c in byEnd.take(MAX_BLOCKER_TRIES)) {
                    val tryR = routeAvoiding(excluded.values.filter { it.id != c.id })
                    if (tryR != null) { culprit = c; r = tryR; break }
                }
                excluded.remove(culprit.id)
                unavoidable[culprit.id] = Unavoidable(culprit, UnavoidableReason.NO_WAY_AROUND)
                if (r == null) r = routeAvoiding(excluded.values)
            }
            val next = r ?: fastest
            if (next.sameAs(current)) break
            current = next
        }

        // Step 4: waypoint nudges (FlockHopper's fallback) for cameras still on the route.
        var remaining = avoidable(current)
        var tries = 0
        nudging@ for (hit in remaining.toList()) {
            if (remaining.none { it.camera.id == hit.camera.id }) continue
            val seg = hit.segmentIndex.coerceIn(0, current.points.size - 2)
            val travel = Geo.bearing(current.points[seg], current.points[seg + 1])
            for (d in settings.nudgeDistancesM) for (side in listOf(90.0, -90.0)) {
                if (tries >= settings.maxNudges) break@nudging
                tries++
                progress(PlanStage.Nudging(tries))
                val w = Geo.destination(hit.camera.pos, travel + side, d)
                val r = runCatching { routeAvoiding(excluded.values, listOf(w)) }.getOrNull() ?: continue
                val left = avoidable(r)
                if (left.size < remaining.size && left.none { it.camera.id == hit.camera.id }) {
                    current = r; remaining = left
                    continue@nudging
                }
            }
        }
        remaining.forEach { unavoidable.putIfAbsent(it.camera.id, Unavoidable(it.camera, UnavoidableReason.NO_WAY_AROUND)) }
        val fewest = current

        // Step 6: the detour budget. Re-admit cameras by road class until a route fits.
        val budget = settings.budget
        val relaxed = ArrayList<Route>()
        var overS: Double? = null
        if (!budget.fits(fastest.durationS, fewest.durationS) && excluded.isNotEmpty()) {
            overS = fewest.durationS - fastest.durationS
            progress(PlanStage.CheckingDetour)
            val classOf = cameraRoadClasses(excluded.values, listOf(fastest) + alternates)
            var admitted = emptySet<String>()
            for (level in 0..6) {
                val now = excluded.values.filter { (classOf[it.id]?.relaxOrder ?: 6) <= level }.map { it.id }.toSet()
                if (now == admitted) continue
                admitted = now
                val r = routeAvoiding(excluded.values.filter { it.id !in admitted }) ?: continue
                relaxed += r
                if (budget.fits(fastest.durationS, r.durationS)) break
            }
        }

        // Step 7: Balanced, the best time + 120 s per camera among everything seen that fits the budget.
        val candidates = (listOf(fastest) + alternates + fewest + relaxed)
        fun score(r: Route) = r.durationS + settings.cameraCostS * index.hits(r.points).size
        val balanced = candidates.filter { budget.fits(fastest.durationS, it.durationS) }.minByOrNull(::score) ?: fastest
        return LegPlan(fastest, fewest, balanced, unavoidable, overS)
    }

    /** The road class each camera sits on, read from whichever candidate route passes it. */
    private fun cameraRoadClasses(cams: Collection<Camera>, routes: List<Route>): Map<String, RoadClass> {
        val out = HashMap<String, RoadClass>()
        for (r in routes) {
            val hits = index.hits(r.points).filter { h -> cams.any { it.id == h.camera.id } && h.camera.id !in out }
            if (hits.isEmpty()) continue
            val classes = engine.roadClasses(r) ?: continue
            for (h in hits) classes.getOrNull(h.segmentIndex)?.let { out[h.camera.id] = it }
        }
        return out
    }

    /**
     * Visits [stops] (start fixed, destination fixed) in the order with the least total time.
     * Exact for up to 8 intermediate stops; nearest neighbour + 2-opt beyond that.
     */
    fun optimiseOrder(stops: List<LatLon>): List<LatLon> {
        if (stops.size <= 3) return stops
        val n = stops.size
        val m = engine.matrix(stops) ?: Array(n) { i -> DoubleArray(n) { j -> Geo.distance(stops[i], stops[j]) } }
        val mids = (1 until n - 1).toList()
        fun cost(order: List<Int>): Double {
            var c = 0.0; var prev = 0
            for (k in order) { c += m[prev][k]; prev = k }
            return c + m[prev][n - 1]
        }
        val best: List<Int> = if (mids.size <= 8) {
            var bestOrder = mids; var bestCost = cost(mids)
            permutations(mids) { p -> val c = cost(p); if (c < bestCost) { bestCost = c; bestOrder = p.toList() } }
            bestOrder
        } else {
            val order = ArrayList<Int>(); val left = mids.toMutableSet(); var cur = 0
            while (left.isNotEmpty()) { val nx = left.minBy { m[cur][it] }; order += nx; left -= nx; cur = nx }
            var improved = true
            while (improved) {
                improved = false
                for (i in 0 until order.size - 1) for (j in i + 1 until order.size) {
                    val cand = order.subList(0, i) + order.subList(i, j + 1).reversed() + order.subList(j + 1, order.size)
                    if (cost(cand) < cost(order) - 1e-6) { order.clear(); order.addAll(cand); improved = true }
                }
            }
            order
        }
        return listOf(stops[0]) + best.map { stops[it] } + stops[n - 1]
    }

    private fun permutations(items: List<Int>, visit: (List<Int>) -> Unit) {
        val a = items.toMutableList()
        fun go(k: Int) {
            if (k == a.size) { visit(a); return }
            for (i in k until a.size) {
                a[k] = a[i].also { a[i] = a[k] }
                go(k + 1)
                a[k] = a[i].also { a[i] = a[k] }
            }
        }
        go(0)
    }
}

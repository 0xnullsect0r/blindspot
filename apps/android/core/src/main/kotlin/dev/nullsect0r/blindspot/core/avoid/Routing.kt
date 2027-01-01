package dev.nullsect0r.blindspot.core.avoid

import dev.nullsect0r.blindspot.core.geo.LatLon

/** OSM road classes as Valhalla reports them (edge.road_class), most important first. */
enum class RoadClass(val wire: String, val relaxOrder: Int) {
    MOTORWAY("motorway", 0), TRUNK("trunk", 0), PRIMARY("primary", 1), SECONDARY("secondary", 2),
    TERTIARY("tertiary", 3), UNCLASSIFIED("unclassified", 4), RESIDENTIAL("residential", 4), SERVICE("service_other", 5);

    companion object {
        fun parse(s: String?): RoadClass? = entries.firstOrNull { it.wire == s } ?: if (s == "service") SERVICE else null
    }
}

data class Step(
    val instruction: String,
    val type: String,
    val modifier: String?,
    val name: String?,
    val ref: String?,
    val distanceM: Double,
    val durationS: Double,
    /** First shape index of the step in its route's points. */
    val shapeIndex: Int,
    val exit: Int? = null,
    /** Spoken prompts: speak [Voice.text] when [Voice.beforeEndM] metres remain to this step's end. */
    val voice: List<Voice> = emptyList(),
    /** Banner text for the maneuver that ends this step (the next instruction). */
    val banner: String? = null,
    val lanes: List<Lane> = emptyList(),
    /** Bearing after the maneuver, degrees. */
    val bearingAfter: Double? = null,
)

data class Voice(val beforeEndM: Double, val text: String)

data class Lane(val indications: List<String>, val valid: Boolean, val active: Boolean = false)

/** One route from the engine, already decoded. [raw] is the engine's own JSON for this route (for navigation). */
data class Route(
    val points: List<LatLon>,
    val durationS: Double,
    val distanceM: Double,
    val steps: List<Step> = emptyList(),
    /** Speed limit per shape segment in km/h, when known. */
    val maxSpeedKmh: List<Double?>? = null,
    val raw: String? = null,
) {
    /** Street name at a shape segment, from the step that covers it. */
    fun streetAt(segment: Int): String? {
        var best: Step? = null
        for (s in steps) if (s.shapeIndex <= segment) best = s else break
        return best?.let { listOfNotNull(it.name?.takeIf(String::isNotBlank), it.ref?.takeIf(String::isNotBlank)).firstOrNull() }
    }

    /** Same road on the ground: equal shape within a metre or two and the same duration. */
    fun sameAs(o: Route): Boolean =
        Math.abs(durationS - o.durationS) < 1.0 && Math.abs(distanceM - o.distanceM) < 5.0 && points.size == o.points.size
}

data class RouteRequest(
    /** Two or more: start, through points (nudges; no stop there), destination. Stops are separate legs. */
    val locations: List<LatLon>,
    /** Closed rings to avoid. */
    val exclude: List<List<LatLon>> = emptyList(),
    /** How many alternates to ask for (0–2). */
    val alternates: Int = 0,
    /** Penalise service and track roads (FlockHopper's road penalties). */
    val avoidMinorRoads: Boolean = true,
    /** The direction of travel at the start, for re-routes while driving. */
    val headingDeg: Double? = null,
    /**
     * Turn-by-turn (steps, banners, voice, speed limits). The planner's search rounds only need the shape and
     * the time, which costs Valhalla far less on a long route and is a fraction of the response to parse;
     * the routes it finally offers are fetched again with detail.
     */
    val detail: Boolean = true,
)

/** A routing engine (on the phone: Valhalla via valhalla-mobile). Implementations must be thread-safe or confined by the caller. */
interface RoutingEngine {
    /** The best route first, then alternates. Null when no route exists (e.g. every way out is excluded). */
    fun route(req: RouteRequest): List<Route>?

    /** Road class of every shape segment of [route]; null when unknown. Used for detour-budget relaxation. */
    fun roadClasses(route: Route): List<RoadClass?>? = null

    /** Durations in seconds between every pair, for stop-order optimisation; null to fall back to distance. */
    fun matrix(points: List<LatLon>): Array<DoubleArray>? = null
}

/** [msg] is English, for logs and tests; apps show their own words for [reason] (and [code], Valhalla's error). */
class NoRouteException(val reason: NoRouteReason, msg: String, val code: Int? = null) : Exception(msg)

enum class NoRouteReason { NO_ROAD, MISSING_PACK, ENGINE }

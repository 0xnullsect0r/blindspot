package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.RoadClass
import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.avoid.RouteRequest
import dev.nullsect0r.blindspot.core.avoid.RoutingEngine
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.LocalFrame
import dev.nullsect0r.blindspot.core.geo.Planar
import java.util.PriorityQueue

/**
 * A tiny routing engine over a hand-built road graph, honouring exclude polygons the way
 * Valhalla does (an edge that touches a ring is unusable). Lets the planner's guarantees be
 * tested without native code.
 */
class GridEngine(val origin: LatLon = LatLon(45.21, -123.19)) : RoutingEngine {
    val frame = LocalFrame(origin)
    val nodes = ArrayList<LatLon>()
    data class Edge(val a: Int, val b: Int, val kmh: Double, val cls: RoadClass)
    val edges = ArrayList<Edge>()
    private val adj = HashMap<Int, MutableList<Int>>()
    var calls = 0

    fun node(xM: Double, yM: Double): Int { nodes += frame.toLatLon(xM, yM); return nodes.lastIndex }
    fun at(xM: Double, yM: Double) = frame.toLatLon(xM, yM)

    fun road(a: Int, b: Int, kmh: Double = 50.0, cls: RoadClass = RoadClass.RESIDENTIAL) {
        edges += Edge(a, b, kmh, cls)
        adj.getOrPut(a) { ArrayList() } += edges.lastIndex
        adj.getOrPut(b) { ArrayList() } += edges.lastIndex
    }

    /** A road through several nodes. */
    fun path(vararg ns: Int, kmh: Double = 50.0, cls: RoadClass = RoadClass.RESIDENTIAL) {
        for (i in 1 until ns.size) road(ns[i - 1], ns[i], kmh, cls)
    }

    private fun nearest(p: LatLon) = nodes.indices.minBy { Geo.distance(nodes[it], p) }

    private fun blocked(e: Edge, rings: List<List<LatLon>>): Boolean = rings.any { ring ->
        val f = LocalFrame(ring[0])
        val xs = DoubleArray(ring.size) { f.x(ring[it]) }; val ys = DoubleArray(ring.size) { f.y(ring[it]) }
        val a = nodes[e.a]; val b = nodes[e.b]
        val ax = f.x(a); val ay = f.y(a); val bx = f.x(b); val by = f.y(b)
        Planar.pointInPolygon(ax, ay, xs, ys) || Planar.pointInPolygon(bx, by, xs, ys) ||
            (1 until ring.size).any { i -> Planar.segSegIntersect(ax, ay, bx, by, xs[i - 1], ys[i - 1], xs[i], ys[i]) }
    }

    private fun time(e: Edge) = Geo.distance(nodes[e.a], nodes[e.b]) / (e.kmh / 3.6)

    private fun dijkstra(s: Int, t: Int, rings: List<List<LatLon>>, extra: (Int) -> Double = { 0.0 }): Pair<List<Int>, List<Int>>? {
        val dist = HashMap<Int, Double>(); val prev = HashMap<Int, Int>()
        val pq = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        dist[s] = 0.0; pq += 0.0 to s
        while (pq.isNotEmpty()) {
            val (d, u) = pq.poll()
            if (d > dist[u]!!) continue
            if (u == t) break
            for (ei in adj[u] ?: emptyList()) {
                val e = edges[ei]
                if (blocked(e, rings)) continue
                val v = if (e.a == u) e.b else e.a
                val nd = d + time(e) + extra(ei)
                if (nd < (dist[v] ?: Double.MAX_VALUE)) { dist[v] = nd; prev[v] = ei; pq += nd to v }
            }
        }
        if (t !in dist) return null
        val ns = ArrayList<Int>(); val es = ArrayList<Int>()
        var c = t
        ns += c
        while (c != s) { val ei = prev[c]!!; es += ei; val e = edges[ei]; c = if (e.a == c) e.b else e.a; ns += c }
        return ns.reversed() to es.reversed()
    }

    private fun build(nodeSeq: List<Int>, edgeSeq: List<Int>): Route {
        val pts = nodeSeq.map { nodes[it] }
        return Route(pts, edgeSeq.sumOf { time(edges[it]) }, Geo.length(pts), raw = "{\"code\":\"Ok\",\"routes\":[]}").also { lastEdges[it] = edgeSeq }
    }

    private val lastEdges = HashMap<Route, List<Int>>()

    override fun route(req: RouteRequest): List<Route>? {
        calls++
        val stops = req.locations.map(::nearest)
        val ns = ArrayList<Int>(); val es = ArrayList<Int>()
        for (i in 1 until stops.size) {
            val (n, e) = dijkstra(stops[i - 1], stops[i], req.exclude) ?: return null
            if (ns.isEmpty()) ns += n else ns += n.drop(1)
            es += e
        }
        val best = build(ns, es)
        val out = arrayListOf(best)
        if (req.alternates > 0 && stops.size == 2) {
            val used = es.toSet()
            dijkstra(stops[0], stops[1], req.exclude) { if (it in used) 600.0 else 0.0 }?.let { (n, e) ->
                val alt = build(n, e)
                if (!alt.sameAs(best)) out += alt
            }
        }
        return out
    }

    override fun roadClasses(route: Route): List<RoadClass?>? = lastEdges[route]?.map { edges[it].cls }
}

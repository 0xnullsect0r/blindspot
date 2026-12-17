package dev.nullsect0r.blindspot.core.geo

import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.ZoneSettings

/** A closed ring (first point not repeated) the route must not touch. */
class Zone(val camera: Camera, val ring: List<LatLon>) {
    val bbox: BBox = BBox.of(ring)

    private val frame = LocalFrame(camera.pos)
    private val xs = DoubleArray(ring.size) { frame.x(ring[it]) }
    private val ys = DoubleArray(ring.size) { frame.y(ring[it]) }

    fun contains(p: LatLon) = Planar.pointInPolygon(frame.x(p), frame.y(p), xs, ys)

    /** True when segment ab touches the zone (crosses an edge or lies inside). */
    fun intersectsSegment(a: LatLon, b: LatLon): Boolean {
        val ax = frame.x(a); val ay = frame.y(a); val bx = frame.x(b); val by = frame.y(b)
        if (Planar.pointInPolygon(ax, ay, xs, ys) || Planar.pointInPolygon(bx, by, xs, ys)) return true
        var j = xs.size - 1
        for (i in xs.indices) {
            if (Planar.segSegIntersect(ax, ay, bx, by, xs[j], ys[j], xs[i], ys[i])) return true
            j = i
        }
        return false
    }

    /** The ring closed, for GeoJSON and Valhalla. */
    fun closedRing(): List<LatLon> = ring + ring.first()
}

/**
 * PLAN §4: a known direction becomes a wedge of the user's camera distance with the camera's
 * field of view, plus a small disc around the pole (a keyhole); no direction (or directional
 * zones off) becomes a disc of the camera distance. One wedge per direction.
 */
object Zones {
    private const val ARC_STEP = 14.0
    private const val DISC_SIDES = 12

    fun forCamera(cam: Camera, s: ZoneSettings): List<Zone> {
        if (!s.directional || !cam.hasDirection) return listOf(Zone(cam, disc(cam.pos, s.rangeM, DISC_SIDES)))
        val fov = (s.fovDeg ?: cam.fovDeg).coerceIn(10.0, 360.0)
        if (fov >= 359.0) return listOf(Zone(cam, disc(cam.pos, s.rangeM, DISC_SIDES)))
        return cam.directions.map { dir -> Zone(cam, keyhole(cam.pos, dir, fov, s.rangeM, s.poleM.coerceAtMost(s.rangeM))) }
    }

    fun disc(c: LatLon, r: Double, sides: Int): List<LatLon> =
        (0 until sides).map { Geo.destination(c, 360.0 * it / sides, r) }

    fun keyhole(c: LatLon, dir: Double, fov: Double, r: Double, pole: Double): List<LatLon> {
        val half = fov / 2
        val out = ArrayList<LatLon>()
        // Outer arc, clockwise from dir - half to dir + half.
        val steps = maxOf(2, Math.ceil(fov / ARC_STEP).toInt())
        for (i in 0..steps) out += Geo.destination(c, dir - half + fov * i / steps, r)
        // The pole disc the long way round, from dir + half back to dir - half.
        val rest = 360 - fov
        val pSteps = maxOf(3, Math.ceil(rest / 60.0).toInt())
        for (i in 0..pSteps) out += Geo.destination(c, dir + half + rest * i / pSteps, pole)
        return out
    }
}

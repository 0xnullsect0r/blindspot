package dev.nullsect0r.blindspot.core.geo

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** WGS84 position. */
data class LatLon(val lat: Double, val lon: Double) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "Out of range: $lat,$lon" }
    }

    override fun toString(): String = "%.6f,%.6f".format(java.util.Locale.ROOT, lat, lon)
}

/** Axis-aligned box in degrees. */
data class BBox(val west: Double, val south: Double, val east: Double, val north: Double) {
    fun intersects(o: BBox) = west <= o.east && o.west <= east && south <= o.north && o.south <= north
    fun contains(p: LatLon) = p.lon in west..east && p.lat in south..north
    fun union(o: BBox) = BBox(min(west, o.west), min(south, o.south), max(east, o.east), max(north, o.north))
    fun expand(meters: Double): BBox {
        val dLat = meters / Geo.M_PER_DEG_LAT
        val dLon = meters / (Geo.M_PER_DEG_LAT * cos(Math.toRadians((south + north) / 2)).coerceAtLeast(0.01))
        return BBox(west - dLon, south - dLat, east + dLon, north + dLat)
    }
    val center get() = LatLon((south + north) / 2, (west + east) / 2)

    companion object {
        fun of(points: Iterable<LatLon>): BBox {
            var w = 180.0; var s = 90.0; var e = -180.0; var n = -90.0
            for (p in points) { w = min(w, p.lon); e = max(e, p.lon); s = min(s, p.lat); n = max(n, p.lat) }
            return BBox(w, s, e, n)
        }
    }
}

object Geo {
    const val EARTH_R = 6_371_008.8
    const val M_PER_DEG_LAT = 111_195.08

    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing a→b, degrees 0..360 clockwise from north. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val la = Math.toRadians(a.lat); val lb = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lon - a.lon)
        val y = sin(dl) * cos(lb)
        val x = cos(la) * sin(lb) - sin(la) * cos(lb) * cos(dl)
        return norm360(Math.toDegrees(atan2(y, x)))
    }

    fun destination(from: LatLon, bearingDeg: Double, meters: Double): LatLon {
        val d = meters / EARTH_R
        val b = Math.toRadians(bearingDeg)
        val la = Math.toRadians(from.lat); val lo = Math.toRadians(from.lon)
        val la2 = asin(sin(la) * cos(d) + cos(la) * sin(d) * cos(b))
        val lo2 = lo + atan2(sin(b) * sin(d) * cos(la), cos(d) - sin(la) * sin(la2))
        var lon = Math.toDegrees(lo2)
        if (lon > 180) lon -= 360 else if (lon < -180) lon += 360
        return LatLon(Math.toDegrees(la2).coerceIn(-90.0, 90.0), lon)
    }

    fun norm360(d: Double): Double { val r = d % 360.0; return if (r < 0) r + 360.0 else r }

    /** Smallest absolute difference between two bearings, 0..180. */
    fun angleDiff(a: Double, b: Double): Double { val d = abs(norm360(a) - norm360(b)); return if (d > 180) 360 - d else d }

    fun cardinal(deg: Double): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return names[((norm360(deg) + 22.5) / 45).toInt() % 8]
    }

    fun length(points: List<LatLon>): Double {
        var s = 0.0
        for (i in 1 until points.size) s += distance(points[i - 1], points[i])
        return s
    }
}

/** Local equirectangular frame in metres around [origin]; accurate to well under 1 % within a few km. */
class LocalFrame(val origin: LatLon) {
    private val kx = Geo.M_PER_DEG_LAT * cos(Math.toRadians(origin.lat))
    fun x(p: LatLon) = (p.lon - origin.lon) * kx
    fun y(p: LatLon) = (p.lat - origin.lat) * Geo.M_PER_DEG_LAT
    fun toLatLon(x: Double, y: Double) = LatLon(origin.lat + y / Geo.M_PER_DEG_LAT, origin.lon + x / kx)
}

/** Planar helpers on (x, y) metres. */
object Planar {
    fun segSegIntersect(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, dx: Double, dy: Double): Boolean {
        val d1 = cross(cx, cy, dx, dy, ax, ay)
        val d2 = cross(cx, cy, dx, dy, bx, by)
        val d3 = cross(ax, ay, bx, by, cx, cy)
        val d4 = cross(ax, ay, bx, by, dx, dy)
        if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true
        if (d1 == 0.0 && onSeg(cx, cy, dx, dy, ax, ay)) return true
        if (d2 == 0.0 && onSeg(cx, cy, dx, dy, bx, by)) return true
        if (d3 == 0.0 && onSeg(ax, ay, bx, by, cx, cy)) return true
        if (d4 == 0.0 && onSeg(ax, ay, bx, by, dx, dy)) return true
        return false
    }

    private fun cross(ax: Double, ay: Double, bx: Double, by: Double, px: Double, py: Double) =
        (bx - ax) * (py - ay) - (by - ay) * (px - ax)

    private fun onSeg(ax: Double, ay: Double, bx: Double, by: Double, px: Double, py: Double) =
        px in min(ax, bx)..max(ax, bx) && py in min(ay, by)..max(ay, by)

    fun pointInPolygon(px: Double, py: Double, xs: DoubleArray, ys: DoubleArray): Boolean {
        var inside = false
        var j = xs.size - 1
        for (i in xs.indices) {
            if ((ys[i] > py) != (ys[j] > py) && px < (xs[j] - xs[i]) * (py - ys[i]) / (ys[j] - ys[i]) + xs[i]) inside = !inside
            j = i
        }
        return inside
    }

    /** Distance from p to segment ab, and the fraction t along ab of the closest point. */
    fun pointSegDistance(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Pair<Double, Double> {
        val vx = bx - ax; val vy = by - ay
        val len2 = vx * vx + vy * vy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * vx + (py - ay) * vy) / len2).coerceIn(0.0, 1.0)
        val qx = ax + t * vx; val qy = ay + t * vy
        return sqrt((px - qx) * (px - qx) + (py - qy) * (py - qy)) to t
    }
}

/** Google polyline encoding with a given precision (Valhalla uses 6). */
object Polyline {
    fun decode(s: String, precision: Int = 6): List<LatLon> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLon>(s.length / 4)
        var i = 0; var lat = 0L; var lon = 0L
        while (i < s.length) {
            var shift = 0; var result = 0L; var b: Int
            do { b = s[i++].code - 63; result = result or ((b and 0x1f).toLong() shl shift); shift += 5 } while (b >= 0x20)
            lat += if (result and 1L != 0L) (result shr 1).inv() else result shr 1
            shift = 0; result = 0L
            do { b = s[i++].code - 63; result = result or ((b and 0x1f).toLong() shl shift); shift += 5 } while (b >= 0x20)
            lon += if (result and 1L != 0L) (result shr 1).inv() else result shr 1
            out += LatLon(lat / factor, lon / factor)
        }
        return out
    }

    fun encode(points: List<LatLon>, precision: Int = 6): String {
        val factor = Math.pow(10.0, precision.toDouble())
        val sb = StringBuilder()
        var pLat = 0L; var pLon = 0L
        for (p in points) {
            val lat = (p.lat * factor).roundToLong(); val lon = (p.lon * factor).roundToLong()
            enc(lat - pLat, sb); enc(lon - pLon, sb)
            pLat = lat; pLon = lon
        }
        return sb.toString()
    }

    private fun enc(v: Long, sb: StringBuilder) {
        var x = if (v < 0) (v shl 1).inv() else v shl 1
        while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
        sb.append((x + 63).toInt().toChar())
    }
}


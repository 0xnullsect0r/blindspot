package dev.nullsect0r.blindspot.core.nav

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.LocalFrame
import dev.nullsect0r.blindspot.core.geo.Planar

/** A mobile pin from Ghost Kit (a sighting: police gear, a drone, a tracker), for in-car alerts. Times are epoch ms. */
data class Pin(val id: String, val pos: LatLon, val category: String, val radiusM: Double, val lastSeenMs: Long?, val expiresAtMs: Long?)

/** A pin the route passes: where along the route (metres from its start) and how far off the line. */
data class PinHit(val pin: Pin, val alongM: Double, val offM: Double)

/** An imminent pin: [distanceM] ahead along the route when it fired, at [alongM] on the route. */
data class PinAlert(val pin: Pin, val distanceM: Double, val alongM: Double)

/**
 * In-car alerts for Ghost Kit sightings, mirroring the camera path: [hits] places the pins on the route like
 * [dev.nullsect0r.blindspot.core.geo.CameraIndex.hits] places cameras, and [onRoute] is fed the distance travelled
 * along the route (from [Navigator]) like [Alerter.onRoute]. Each pin alerts once per trip, ahead of the driver by a
 * lead distance that grows with speed.
 */
class PinAlerter(
    /** The shortest lead, used when slow or the speed is unknown (the camera alert's first distance). */
    var minLeadM: Double = 400.0,
    /** Seconds of driving the alert should come ahead of the pin. */
    val leadS: Double = 30.0,
    val maxLeadM: Double = 1600.0,
) {
    private val fired = HashSet<String>()

    fun leadM(speedMps: Double?): Double = maxOf(minLeadM, ((speedMps ?: 0.0) * leadS).coerceAtMost(maxLeadM))

    /** The nearest pin ahead within the lead distance that hasn't alerted this trip and hasn't expired, or null. */
    fun onRoute(hits: List<PinHit>, alongM: Double, speedMps: Double?, nowMs: Long): PinAlert? {
        val lead = leadM(speedMps)
        for (h in hits.sortedBy { it.alongM }) {
            val d = h.alongM - alongM
            if (d < 0 || d > lead) continue // behind us, or not yet
            if (h.pin.expiresAtMs != null && h.pin.expiresAtMs <= nowMs) continue
            if (fired.add(h.pin.id)) return PinAlert(h.pin, d, h.alongM)
        }
        return null
    }

    /** A new trip: every pin may alert again. Re-routes keep the memory, so a pin alerts once per trip. */
    fun reset() = fired.clear()

    companion object {
        /** Pins too far from the line to matter even with a large merge radius. */
        const val MAX_OFF_M = 200.0

        /**
         * Pins within their radius (at most [MAX_OFF_M]) of the route line, with the distance along it to the closest
         * point, in route order.
         */
        fun hits(points: List<LatLon>, pins: List<Pin>): List<PinHit> {
            if (points.size < 2 || pins.isEmpty()) return emptyList()
            val cum = DoubleArray(points.size).also { for (i in 1 until points.size) it[i] = it[i - 1] + Geo.distance(points[i - 1], points[i]) }
            return pins.mapNotNull { pin ->
                val f = LocalFrame(pin.pos)
                var best = Double.MAX_VALUE; var bestAlong = 0.0
                for (i in 0 until points.size - 1) {
                    val a = points[i]; val b = points[i + 1]
                    val (d, t) = Planar.pointSegDistance(0.0, 0.0, f.x(a), f.y(a), f.x(b), f.y(b))
                    if (d < best) { best = d; bestAlong = cum[i] + t * (cum[i + 1] - cum[i]) }
                }
                if (best <= pin.radiusM.coerceAtMost(MAX_OFF_M)) PinHit(pin, bestAlong, best) else null
            }.sortedBy { it.alongM }
        }
    }
}

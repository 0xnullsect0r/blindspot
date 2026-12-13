package dev.nullsect0r.blindspot.core.nav

import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.model.Camera

/** Custom alerts (FlockHopper Pro, free here): distances, per-brand switches, quiet hours. */
data class AlertSettings(
    val enabled: Boolean = true,
    /** Alert when this far from the camera (first) and again when close (second); metres. */
    val farM: Double = 400.0,
    val nearM: Double = 120.0,
    val mutedBrands: Set<String> = emptySet(),
    /** Minutes after midnight; equal values = no quiet hours. During quiet hours alerts are visual and haptic only. */
    val quietStartMin: Int = 0,
    val quietEndMin: Int = 0,
    val speak: Boolean = true,
) {
    fun quietAt(minuteOfDay: Int): Boolean = when {
        quietStartMin == quietEndMin -> false
        quietStartMin < quietEndMin -> minuteOfDay in quietStartMin until quietEndMin
        else -> minuteOfDay >= quietStartMin || minuteOfDay < quietEndMin
    }

    fun wants(c: Camera) = enabled && (c.brand == null || c.brand !in mutedBrands)
}

enum class AlertLevel { FAR, NEAR }

data class CameraAlert(val camera: Camera, val distanceM: Double, val level: AlertLevel, val unavoidable: Boolean = false)

/**
 * Decides when to alert, once per camera per level. On a route it is fed the route's cameras
 * ahead (distance along the route); in free drive it looks ahead along the heading.
 */
class Alerter(var settings: AlertSettings = AlertSettings()) {
    private val fired = HashMap<String, AlertLevel>()

    /** Route mode: cameras ahead with distance along the route to their zone. */
    fun onRoute(ahead: List<Pair<Camera, Double>>, unavoidable: Set<String> = emptySet()): CameraAlert? {
        for ((c, d) in ahead) {
            if (!settings.wants(c) || d < -20) continue
            val lvl = when {
                d <= settings.nearM -> AlertLevel.NEAR
                d <= settings.farM -> AlertLevel.FAR
                else -> continue
            }
            if (fire(c.id, lvl)) return CameraAlert(c, d.coerceAtLeast(0.0), lvl, c.id in unavoidable)
        }
        return null
    }

    /** Free drive: cameras within the far distance and roughly ahead (±40° of the heading). */
    fun freeDrive(fix: Fix, index: CameraIndex): CameraAlert? {
        val heading = fix.bearingDeg?.takeIf { (fix.speedMps ?: 0.0) > 2 } ?: return null
        val near = index.camerasNear(fix.pos, settings.farM)
        // Forget cameras well behind us so they can alert again on a later pass.
        val nearIds = near.map { it.id }.toSet()
        fired.keys.retainAll(nearIds)
        val ahead = near.mapNotNull { c ->
            val d = Geo.distance(fix.pos, c.pos)
            if (d > 30 && Geo.angleDiff(Geo.bearing(fix.pos, c.pos), heading) > 40) null else c to d
        }.sortedBy { it.second }
        return onRoute(ahead)
    }

    private fun fire(id: String, lvl: AlertLevel): Boolean {
        val prev = fired[id]
        if (prev == lvl || prev == AlertLevel.NEAR) return false
        fired[id] = lvl
        return true
    }

    fun reset() = fired.clear()
}

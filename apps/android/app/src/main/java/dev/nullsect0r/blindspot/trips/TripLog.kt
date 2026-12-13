package dev.nullsect0r.blindspot.trips

import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.Polyline
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.data.Trip
import dev.nullsect0r.blindspot.data.TripCamera

/**
 * Trips & exposure (PLAN §10 #51): each drive's track and the cameras whose zone it entered,
 * kept in the encrypted database on the phone, deleted after N days (default 90).
 */
class TripLog(private val g: Graph, mode: String, title: String?) {
    private val started = System.currentTimeMillis()
    private var id: Long = 0
    private val track = ArrayList<LatLon>()
    private val seen = HashSet<String>()
    private var dist = 0.0
    private val trip = Trip(startedAt = started, mode = mode, title = title)
    private val enabled = g.settings.now.tripLogOn

    suspend fun start() { if (enabled) id = g.db.trips().insert(trip) }

    suspend fun onFix(p: LatLon, now: Long) {
        if (!enabled || id == 0L) return
        val last = track.lastOrNull()
        if (last == null || Geo.distance(last, p) > 15) { if (last != null) dist += Geo.distance(last, p); track += p }
        for (z in g.cameras.set.value.index.zonesContaining(p)) {
            val c: Camera = z.camera
            if (seen.add(c.id)) g.db.trips().addCamera(TripCamera(id, c.id, c.lat, c.lon, c.brand, c.operator, now))
        }
        if (track.size % 20 == 0) save(null)
    }

    /** Drives under 200 m that passed no camera (a cancelled start) aren't kept. */
    suspend fun finish() {
        if (!enabled || id == 0L) return
        if (dist < 200 && seen.isEmpty()) g.db.trips().delete(id) else save(System.currentTimeMillis())
    }

    private suspend fun save(end: Long?) {
        g.db.trips().update(trip.copy(id = id, endedAt = end, distanceM = dist, cameras = seen.size, track = Polyline.encode(track)))
    }

    companion object {
        suspend fun prune(g: Graph) = runCatching {
            val days = g.settings.now.tripRetentionDays
            if (days > 0) { g.db.trips().deleteBefore(System.currentTimeMillis() - days * 86_400_000L); g.db.trips().orphanCameras() }
        }
    }
}

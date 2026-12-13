package dev.nullsect0r.blindspot.cameras

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.nullsect0r.blindspot.MainActivity
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.data.CameraChange
import dev.nullsect0r.blindspot.data.Db

/**
 * Watched areas (PLAN §10 #54): after each camera refresh, diff the cameras inside each area
 * against the last check, log the change and notify. Done on the phone from the deltas.
 */
class WatchedAreas(private val ctx: Context, private val db: Db, private val cameras: CameraRepo) {
    suspend fun check() {
        cameras.reloadNow()
        val set = cameras.set.value
        if (set.cameras.isEmpty()) return
        val now = System.currentTimeMillis()
        for (a in db.cameras().areasNow()) {
            val center = dev.nullsect0r.blindspot.core.geo.LatLon(a.lat, a.lon)
            val inside = set.index.camerasNear(center, a.radiusM).associateBy { it.id }
            val known = a.known.split(',').filter { it.isNotBlank() }.toSet()
            if (a.checkedAt == 0L) { db.cameras().upsertArea(a.copy(known = inside.keys.joinToString(","), checkedAt = now)); continue }
            val added = inside.keys - known
            val removed = known - inside.keys
            for (id in added) { val c = inside[id]!!; db.cameras().addChange(CameraChange(areaId = a.id, cameraId = id, added = true, lat = c.lat, lon = c.lon, brand = c.brand, at = now)) }
            for (id in removed) db.cameras().addChange(CameraChange(areaId = a.id, cameraId = id, added = false, lat = a.lat, lon = a.lon, brand = null, at = now))
            if (added.isNotEmpty() || removed.isNotEmpty()) notify(a.name, added.size, removed.size, a.id.toInt())
            db.cameras().upsertArea(a.copy(known = inside.keys.joinToString(","), checkedAt = now))
        }
    }

    private fun notify(name: String, added: Int, removed: Int, id: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_watched_areas), NotificationManager.IMPORTANCE_DEFAULT))
        val text = listOfNotNull(
            added.takeIf { it > 0 }?.let { ctx.resources.getQuantityString(R.plurals.watched_new_cameras, it, it) },
            removed.takeIf { it > 0 }?.let { ctx.resources.getQuantityString(R.plurals.watched_removed, it, it) },
        ).joinToString(", ")
        val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_CAMERAS), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(1000 + id, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(name).setContentText(text).setContentIntent(pi).setAutoCancel(true).build())
        }
    }

    companion object { const val CHANNEL = "watched" }
}


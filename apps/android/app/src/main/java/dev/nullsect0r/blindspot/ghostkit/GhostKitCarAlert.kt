package dev.nullsect0r.blindspot.ghostkit

import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.model.Alert
import androidx.car.app.model.CarText
import android.content.Context
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.nav.PinAlert
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.ui.Format
import kotlin.math.roundToInt

/** A Ghost Kit alert on the car's screen: Android Auto's own alert card, gone after 20 s. Never throws. */
object GhostKitCarAlert {
    private var id = 1000

    fun show(car: CarContext, a: GhostAlert) {
        runCatching {
            val title = car.getString(R.string.ghostkit_alert_title, GhostKitText.category(car, a.category))
            val sub = car.getString(R.string.ghostkit_alert_sub, listOf(a.vendor, a.device).filter { it.isNotBlank() }.joinToString(" · "), (a.confidence * 100).roundToInt())
            car.getCarService(AppManager::class.java).showAlert(
                Alert.Builder(id++, CarText.create(title), GhostKitLink.ALERT_SHOW_MS).setSubtitle(CarText.create(sub)).build(),
            )
        }
    }

    /** A Ghost Kit sighting on the route ahead, the same card. */
    fun showPin(car: CarContext, a: PinAlert, units: Units, nowMs: Long = System.currentTimeMillis()) {
        runCatching { car.getCarService(AppManager::class.java).showAlert(pinAlert(car, a, units, nowMs, id++)) }
    }

    /** The card [showPin] shows: "Ghost Kit sighting: police gear", "600 m ahead · 2 h ago", for 20 s. */
    fun pinAlert(ctx: Context, a: PinAlert, units: Units, nowMs: Long, alertId: Int): Alert =
        Alert.Builder(alertId, CarText.create(GhostKitText.pinTitle(ctx, a)), GhostKitLink.ALERT_SHOW_MS)
            .setSubtitle(CarText.create(GhostKitText.pinLine(ctx, a.distanceM, a.pin.lastSeenMs, units, nowMs))).build()
}

object GhostKitText {
    fun category(ctx: Context, c: String): String = ctx.getString(when (c) {
        "tracker" -> R.string.ghostkit_cat_tracker
        "police" -> R.string.ghostkit_cat_police
        "drone" -> R.string.ghostkit_cat_drone
        "alpr", "camera" -> R.string.ghostkit_cat_camera
        "audio_sensor" -> R.string.ghostkit_cat_audio
        else -> R.string.ghostkit_cat_other
    })

    fun pinTitle(ctx: Context, a: PinAlert): String = ctx.getString(R.string.ghostkit_pin_title, category(ctx, a.pin.category))

    /** "600 m ahead · 2 h ago". */
    fun pinLine(ctx: Context, distanceM: Double, lastSeenMs: Long?, units: Units, nowMs: Long): String {
        val d = Format.distance(distanceM.coerceAtLeast(0.0), units)
        return lastSeenMs?.let { ctx.getString(R.string.ghostkit_pin_ahead_seen, d, ago(ctx, it, nowMs)) } ?: ctx.getString(R.string.ghostkit_pin_ahead, d)
    }

    fun ago(ctx: Context, thenMs: Long, nowMs: Long): String {
        val min = ((nowMs - thenMs) / 60_000).coerceAtLeast(0)
        return when {
            min < 1 -> ctx.getString(R.string.ghostkit_ago_now)
            min < 60 -> ctx.getString(R.string.ghostkit_ago_min, min.toInt())
            min < 48 * 60 -> ctx.getString(R.string.ghostkit_ago_h, (min / 60).toInt())
            else -> ctx.getString(R.string.ghostkit_ago_d, (min / 1440).toInt())
        }
    }

    private fun agoSpoken(ctx: Context, thenMs: Long, nowMs: Long): String {
        val min = ((nowMs - thenMs) / 60_000).coerceAtLeast(0)
        val r = ctx.resources
        return when {
            min < 1 -> ctx.getString(R.string.ghostkit_spoken_now)
            min < 60 -> min.toInt().let { r.getQuantityString(R.plurals.ghostkit_spoken_min, it, it) }
            min < 48 * 60 -> (min / 60).toInt().let { r.getQuantityString(R.plurals.ghostkit_spoken_h, it, it) }
            else -> (min / 1440).toInt().let { r.getQuantityString(R.plurals.ghostkit_spoken_d, it, it) }
        }
    }

    /** "Ghost Kit sighting, police gear, 2 hours ago, half a mile ahead." */
    fun pinSpeech(ctx: Context, a: PinAlert, units: Units, nowMs: Long): String {
        val cat = category(ctx, a.pin.category)
        val d = Format.distanceSpoken(ctx, a.distanceM, units)
        return a.pin.lastSeenMs?.let { ctx.getString(R.string.ghostkit_pin_speech_seen, cat, d, agoSpoken(ctx, it, nowMs)) } ?: ctx.getString(R.string.ghostkit_pin_speech, cat, d)
    }
}

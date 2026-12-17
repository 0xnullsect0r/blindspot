package dev.nullsect0r.blindspot.ghostkit

import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.model.Alert
import androidx.car.app.model.CarText
import dev.nullsect0r.blindspot.R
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
}

object GhostKitText {
    fun category(ctx: android.content.Context, c: String): String = ctx.getString(when (c) {
        "tracker" -> R.string.ghostkit_cat_tracker
        "police" -> R.string.ghostkit_cat_police
        "drone" -> R.string.ghostkit_cat_drone
        "alpr", "camera" -> R.string.ghostkit_cat_camera
        "audio_sensor" -> R.string.ghostkit_cat_audio
        else -> R.string.ghostkit_cat_other
    })
}

package dev.nullsect0r.blindspot.car.auto

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.BuildConfig

/**
 * Android Auto. The car opens one session for its main screen and, on cars that offer it (a 2026 Yukon's
 * instrument cluster, for example), a second for the cluster. Both draw Blindspot's own map and show the
 * turn-by-turn from the phone's navigator; nothing about the trip leaves the phone and the car.
 */
class BlindspotCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        if (BuildConfig.DEBUG) HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        else HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()

    override fun onCreateSession(sessionInfo: SessionInfo): Session = BlindspotSession(sessionInfo)
}

class BlindspotSession(private val info: SessionInfo) : Session() {
    private var main: CarNavScreen? = null

    override fun onCreateScreen(intent: Intent): Screen {
        val g = (carContext.applicationContext as App).graph
        if (info.displayType == SessionInfo.DISPLAY_TYPE_CLUSTER) return ClusterScreen(carContext, g)
        return CarNavScreen(carContext, g).also { main = it; handle(intent) }
    }

    /** Voice ("navigate to … with Blindspot") and other apps arrive as CarContext.ACTION_NAVIGATE with a geo: URI. */
    override fun onNewIntent(intent: Intent) = handle(intent)

    private fun handle(intent: Intent) {
        if (intent.action != androidx.car.app.CarContext.ACTION_NAVIGATE) return
        val m = main ?: return
        carContext.getCarService(androidx.car.app.ScreenManager::class.java).popToRoot()
        m.navigateIntent(intent.data)
    }
}

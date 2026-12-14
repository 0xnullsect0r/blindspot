package dev.nullsect0r.blindspot.car.auto

import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Alert
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarText
import androidx.car.app.model.Template
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Videocam
import androidx.lifecycle.lifecycleScope
import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.nav.NavService
import dev.nullsect0r.blindspot.ui.Format
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** What both car screens refresh on: the mode, the route, the progress (sampled), re-routing and mute. */
private fun Graph.carState() = combine(nav.mode, nav.option, nav.progress, nav.rerouting, nav.muted) { m, o, p, r, mu -> listOf(m, o, p?.toManeuverM?.div(10)?.toInt(), p?.stepIndex, r, mu) }
    .distinctUntilChanged()

/**
 * The car's main screen: Blindspot's map (the whole route while navigating), the turn card and arrival
 * estimate drawn by the car, End and Mute; before a trip, Home, Work and Free drive. It also tells the car
 * about the trip (NavigationManager), which is what puts turn-by-turn on clusters and head-up displays.
 */
class CarNavScreen(car: CarContext, private val g: Graph) : Screen(car) {
    private val surface = CarMapSurface(car, "main") { v -> CarMap(g, cluster = false, visible = v) }
    private val navManager = car.getCarService(NavigationManager::class.java)
    private var tripStarted = false
    private var planning: Job? = null
    private var lastAlertId: String? = null

    /** Position for the car's map and Home/Work while no guidance runs (the nav service feeds it otherwise). */
    private val location = dev.nullsect0r.blindspot.nav.LocationSource(car)

    private fun watchLocation(on: Boolean) {
        val guided = g.nav.mode.value == Mode.NAVIGATING || g.nav.mode.value == Mode.FREEDRIVE
        if (!on || guided) { location.stop(); return }
        if (androidx.core.content.ContextCompat.checkSelfPermission(carContext, android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        location.lastKnown()?.let { if (g.nav.fix.value == null) g.nav.fix.value = it }
        runCatching { location.start({ f -> val m = g.nav.mode.value; if (m != Mode.NAVIGATING && m != Mode.FREEDRIVE) g.nav.fix.value = f }) }
    }

    init {
        surface.register()
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = watchLocation(true)
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = watchLocation(false)
        })
        // Guidance has its own location; hand over when it starts and stops.
        lifecycleScope.launch { g.nav.mode.collect { watchLocation(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) } }
        navManager.setNavigationManagerCallback(object : NavigationManagerCallback {
            override fun onStopNavigation() { NavService.stop(carContext) }
            override fun onAutoDriveEnabled() {}
        })
        lifecycleScope.launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            g.carState().sample(1000).collect { invalidate(); updateTrip() }
        }
        // Camera alerts on the car screen as well as spoken and on the phone.
        lifecycleScope.launch {
            g.nav.alert.collect { a ->
                if (a == null || a.camera.id + a.level == lastAlertId) return@collect
                lastAlertId = a.camera.id + a.level
                val units = g.settings.state.value.units
                val title = a.camera.brand?.let { carContext.getString(R.string.alert_brand_camera, it) } ?: carContext.getString(R.string.alert_camera)
                val sub = if (a.distanceM < 60) carContext.getString(R.string.nav_alert_ahead) else carContext.getString(R.string.nav_alert_in, Format.distance(a.distanceM, units))
                if (carContext.carAppApiLevel >= 5) {
                    carContext.getCarService(AppManager::class.java).showAlert(
                        Alert.Builder(a.camera.id.hashCode(), CarText.create(title), 6000)
                            .setSubtitle(CarText.create(if (a.unavoidable) "$sub · ${carContext.getString(R.string.alert_unavoidable)}" else sub))
                            .setIcon(CarIcon.Builder(CarManeuvers.icon(Icons.Outlined.Videocam).icon!!).setTint(CarColor.RED).build())
                            .build(),
                    )
                } else CarToast.makeText(carContext, "$title · $sub", CarToast.LENGTH_LONG).show()
            }
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                surface.release()
                if (tripStarted) runCatching { navManager.navigationEnded() }
            }
        })
    }

    private fun updateTrip() {
        val mode = g.nav.mode.value
        val p = g.nav.progress.value
        val navigating = mode == Mode.NAVIGATING && p != null
        if (navigating && !tripStarted) { runCatching { navManager.navigationStarted() }; tripStarted = true }
        if (!navigating && tripStarted && mode != Mode.NAVIGATING) { runCatching { navManager.navigationEnded() }; tripStarted = false }
        if (navigating && tripStarted) runCatching {
            navManager.updateTrip(CarNavInfo.trip(p!!, g.nav.destName.value, g.settings.state.value.units, g.nav.rerouting.value))
        }
    }

    override fun onGetTemplate(): Template {
        val b = NavigationTemplate.Builder()
        val mode = g.nav.mode.value
        val p = g.nav.progress.value
        val units = g.settings.state.value.units
        val strip = ActionStrip.Builder()
        when (mode) {
            Mode.NAVIGATING -> {
                if (g.nav.rerouting.value || p == null) b.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
                else {
                    b.setNavigationInfo(CarNavInfo.routingInfo(p, units))
                    b.setDestinationTravelEstimate(CarNavInfo.estimate(p.remainingM, p.remainingS, units))
                }
                strip.addAction(muteAction()).addAction(endAction())
            }
            Mode.ARRIVED -> {
                b.setNavigationInfo(MessageInfo.Builder(carContext.getString(R.string.nav_arrived))
                    .setImage(CarManeuvers.icon(Icons.Outlined.Flag)).apply { g.nav.destName.value?.let { setText(it) } }.build())
                strip.addAction(endAction())
            }
            Mode.FREEDRIVE -> {
                b.setNavigationInfo(MessageInfo.Builder(carContext.getString(R.string.free_drive)).setText(carContext.getString(R.string.nav_free_drive_sub)).build())
                strip.addAction(muteAction()).addAction(endAction())
            }
            else -> {
                if (planning?.isActive == true) b.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
                strip.addAction(placeAction(PlaceKind.HOME, R.string.home_place_home))
                strip.addAction(placeAction(PlaceKind.WORK, R.string.home_place_work))
                strip.addAction(Action.Builder().setTitle(carContext.getString(R.string.free_drive)).setOnClickListener {
                    NavService.send(carContext, NavService.ACTION_FREE_DRIVE)
                }.build())
            }
        }
        b.setActionStrip(strip.build())
        return b.build()
    }

    private fun muteAction() = Action.Builder().setTitle(carContext.getString(if (g.nav.muted.value) R.string.unmute else R.string.mute))
        .setOnClickListener { NavService.send(carContext, NavService.ACTION_MUTE) }.build()

    private fun endAction() = Action.Builder().setTitle(carContext.getString(R.string.end))
        .setOnClickListener { NavService.stop(carContext) }.build()

    /** Home / Work: plans on the phone (as the phone does, around cameras) and starts guidance. */
    private fun placeAction(kind: PlaceKind, label: Int) = Action.Builder().setTitle(carContext.getString(label)).setOnClickListener {
        planning?.cancel()
        planning = lifecycleScope.launch {
            invalidate()
            val place = g.db.places().byKind(kind)
            if (place == null) {
                CarToast.makeText(carContext, carContext.getString(R.string.home_place_unset_cd, carContext.getString(label)), CarToast.LENGTH_LONG).show(); return@launch
            }
            val me = g.nav.fix.value
            if (me == null) { CarToast.makeText(carContext, carContext.getString(R.string.home_waiting_gps), CarToast.LENGTH_LONG).show(); return@launch }
            runCatching {
                val plan = g.routing.plan(listOf(me.pos, LatLon(place.lat, place.lon)), g.cameras.loadedIndex(), g.settings.state.value.plan(), me.bearingDeg)
                g.nav.plan.value = plan
                g.nav.option.value = plan.chosen
                g.nav.stops.value = listOf(me.pos, LatLon(place.lat, place.lon))
                g.nav.destName.value = place.name
                g.nav.mode.value = Mode.PREVIEW
                NavService.send(carContext, NavService.ACTION_NAVIGATE)
            }.onFailure { CarToast.makeText(carContext, it.message ?: carContext.getString(R.string.plan_no_route), CarToast.LENGTH_LONG).show() }
        }
        planning?.invokeOnCompletion { invalidate() }
    }.build()
}

/**
 * The instrument cluster: Blindspot's map as a driver's view (heading-up, tilted, the car low and looking
 * ahead, the route and cameras), with the car's own turn card from the same routing info.
 */
class ClusterScreen(car: CarContext, private val g: Graph) : Screen(car) {
    private val surface = CarMapSurface(car, "cluster") { v -> CarMap(g, cluster = true, visible = v) }

    init {
        surface.register()
        lifecycleScope.launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            g.carState().sample(1000).collect { invalidate() }
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) = surface.release()
        })
    }

    override fun onGetTemplate(): Template {
        val b = NavigationTemplate.Builder()
        val p = g.nav.progress.value
        if (g.nav.mode.value == Mode.NAVIGATING && p != null && !g.nav.rerouting.value) {
            val units = g.settings.state.value.units
            b.setNavigationInfo(CarNavInfo.routingInfo(p, units))
            b.setDestinationTravelEstimate(CarNavInfo.estimate(p.remainingM, p.remainingS, units))
        }
        // The cluster takes no actions, but the template requires a strip.
        b.setActionStrip(ActionStrip.Builder().addAction(Action.APP_ICON).build())
        return b.build()
    }
}

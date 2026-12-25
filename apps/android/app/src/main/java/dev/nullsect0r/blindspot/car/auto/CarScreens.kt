package dev.nullsect0r.blindspot.car.auto

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Place
import androidx.lifecycle.lifecycleScope
import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.data.Place
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.nav.NavService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * The car's main screen. Blindspot draws its own interface on the map (CarHud): the turn banner, alerts,
 * trip readouts and controls in the app's style. The template only carries what Android Auto requires:
 * one action (Destinations) and its pan control, which lets the driver drag the map. The trip also goes to
 * the car (NavigationManager), which is what puts turn-by-turn on the car's own cluster and head-up display.
 */
class CarNavScreen(car: CarContext, private val g: Graph) : Screen(car), CarTripOps {
    private val surface = CarMapSurface(car, "main", debug = dev.nullsect0r.blindspot.BuildConfig.DEBUG) { v, input -> CarMap(g, cluster = false, visible = v, input = input, ops = this) }
    private val navManager = car.getCarService(NavigationManager::class.java)
    private var tripStarted = false
    private var planning: Job? = null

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
        if (dev.nullsect0r.blindspot.BuildConfig.DEBUG) GestureReplay.attach(car, surface, lifecycle)
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = watchLocation(true)
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = watchLocation(false)
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                location.stop(); surface.release()
                if (tripStarted) runCatching { navManager.navigationEnded() }
            }
        })
        navManager.setNavigationManagerCallback(object : NavigationManagerCallback {
            override fun onStopNavigation() = end()
            override fun onAutoDriveEnabled() {}
        })
        // Guidance has its own location; hand over when it starts and stops. Tell the car about the trip.
        lifecycleScope.launch {
            g.nav.mode.collect {
                watchLocation(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
                updateTrip()
            }
        }
        // Ghost Kit alerts while driving (docs/spec/app-link.md in Ghost Kit): the host's own alert card.
        lifecycleScope.launch {
            dev.nullsect0r.blindspot.ghostkit.GhostKitLink.alert.collect { a -> if (a != null) dev.nullsect0r.blindspot.ghostkit.GhostKitCarAlert.show(carContext, a) }
        }
        // Ghost Kit sightings on the route ahead (once per pin per trip, decided by NavService).
        lifecycleScope.launch {
            g.nav.pinAlert.collect { a -> if (a != null) dev.nullsect0r.blindspot.ghostkit.GhostKitCarAlert.showPin(carContext, a, g.settings.state.value.units) }
        }
        lifecycleScope.launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            combine(g.nav.progress, g.nav.rerouting) { p, r -> p?.toManeuverM?.div(10)?.toInt() to (p?.stepIndex to r) }
                .distinctUntilChanged().sample(1000).collect { updateTrip() }
        }
    }

    private fun updateTrip() {
        val mode = g.nav.mode.value
        val p = g.nav.progress.value
        val navigating = mode == Mode.NAVIGATING
        if (navigating && !tripStarted) { runCatching { navManager.navigationStarted() }; tripStarted = true }
        if (!navigating && tripStarted) { runCatching { navManager.navigationEnded() }; tripStarted = false }
        if (navigating && p != null) runCatching {
            navManager.updateTrip(CarNavInfo.trip(p, g.nav.destName.value, g.settings.state.value.units == dev.nullsect0r.blindspot.data.Units.METRIC, g.nav.rerouting.value))
        }
    }

    // Android Auto requires one action of its own; the app icon (Blindspot's mark) is the least out of place.
    // Everything else, Destinations included, is Blindspot's own interface on the map.
    override fun onGetTemplate(): Template = NavigationTemplate.Builder()
        .setActionStrip(ActionStrip.Builder().addAction(Action.APP_ICON).build())
        // Android Auto delivers finger drags on the map only in its pan mode, entered from this control.
        .setMapActionStrip(ActionStrip.Builder().addAction(Action.PAN).build())
        .setPanModeListener { panning -> if (panning) surface.input.freeLook.value = true }
        .build()

    // ---- Trip actions (the HUD's buttons and the Destinations list) ----

    override fun mute() { NavService.send(carContext, NavService.ACTION_MUTE) }

    /** End: guidance stops and the route goes away on the car (the phone keeps its plan to edit). */
    override fun end() {
        if (g.nav.mode.value == Mode.NAVIGATING || g.nav.mode.value == Mode.FREEDRIVE) NavService.stop(carContext)
        clear()
    }

    override fun start() { if (g.nav.option.value != null) NavService.send(carContext, NavService.ACTION_NAVIGATE) }

    override fun clear() {
        g.nav.plan.value = null; g.nav.option.value = null; g.nav.stops.value = emptyList(); g.nav.destName.value = null
        g.nav.progress.value = null
        g.nav.mode.value = Mode.IDLE
    }

    override fun freeDrive() { NavService.send(carContext, NavService.ACTION_FREE_DRIVE) }
    override fun go(lat: Double, lon: Double, name: String) = planTo(LatLon(lat, lon), name)
    override fun search() { screenManager.push(CarSearchScreen(carContext, g, this)) }
    override fun select(kind: dev.nullsect0r.blindspot.core.avoid.OptionKind) { g.nav.plan.value?.option(kind)?.let { g.nav.option.value = it } }

    /**
     * Android Auto's navigate intent: "Hey Google, navigate to Powell's with Blindspot", or another app handing
     * over a destination. Coordinates start at once; a name is searched offline and its best match started.
     */
    fun navigateIntent(uri: android.net.Uri?) {
        when (val t = CarIntents.parse(uri?.toString())) {
            is CarIntents.At -> planTo(t.pos, t.label ?: carContext.getString(R.string.car_route))
            is CarIntents.Find -> lifecycleScope.launch {
                val near = g.nav.fix.value?.pos
                val hit = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { g.search.search(t.query, near, 1).firstOrNull() }.getOrNull() }
                if (hit == null) toast(carContext.getString(R.string.car_search_none, t.query)) else planTo(hit.pos, hit.name)
            }
            null -> {}
        }
    }


    /** Plans on the phone, around cameras as the phone does, and starts guidance. */
    fun planTo(dest: LatLon, name: String, start: Boolean = true) {
        planning?.cancel()
        planning = lifecycleScope.launch {
            val me = g.nav.fix.value ?: run { toast(carContext.getString(R.string.home_waiting_gps)); return@launch }
            toast(carContext.getString(R.string.car_planning))
            runCatching {
                val plan = g.routing.plan(listOf(me.pos, dest), g.cameras.loadedIndex(), g.settings.state.value.plan(), me.bearingDeg)
                    .let { dev.nullsect0r.blindspot.ghostkit.GhostKitLink.preferAround(it, dev.nullsect0r.blindspot.ghostkit.GhostKitLink.sightings.value) }
                g.nav.plan.value = plan
                g.nav.option.value = plan.chosen
                g.nav.stops.value = listOf(me.pos, dest)
                g.nav.destName.value = name
                g.nav.mode.value = Mode.PREVIEW
                // Saved places and voice start at once (as Google Maps does); a search result shows its options first.
                if (start) NavService.send(carContext, NavService.ACTION_NAVIGATE)
            }.onFailure { toast(it.message ?: carContext.getString(R.string.plan_no_route)) }
        }
    }

    private fun toast(t: String) = CarToast.makeText(carContext, t, CarToast.LENGTH_LONG).show()
}

/**
 * The instrument cluster: Blindspot's map as a driver's view (heading-up, tilted, the car low and looking
 * ahead, the route and cameras) with its own compact turn readout. The car's native cluster readouts get
 * the trip from the main screen's NavigationManager.
 */
class ClusterScreen(car: CarContext, private val g: Graph) : Screen(car) {
    private val surface = CarMapSurface(car, "cluster", debug = dev.nullsect0r.blindspot.BuildConfig.DEBUG) { v, input -> CarMap(g, cluster = true, visible = v, input = input, ops = NoOps) }

    init {
        surface.register()
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) = surface.release()
        })
    }

    // The cluster takes no input; the template requires an action strip.
    override fun onGetTemplate(): Template = NavigationTemplate.Builder().setActionStrip(ActionStrip.Builder().addAction(Action.APP_ICON).build()).build()

    private object NoOps : CarTripOps {
        override fun mute() {}; override fun end() {}; override fun start() {}; override fun clear() {}
        override fun freeDrive() {}; override fun go(lat: Double, lon: Double, name: String) {}
        override fun search() {}; override fun select(kind: dev.nullsect0r.blindspot.core.avoid.OptionKind) {}
    }
}


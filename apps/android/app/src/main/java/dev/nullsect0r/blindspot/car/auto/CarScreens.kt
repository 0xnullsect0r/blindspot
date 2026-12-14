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
    private val surface = CarMapSurface(car, "main") { v, input -> CarMap(g, cluster = false, visible = v, input = input, ops = this) }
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
            navManager.updateTrip(CarNavInfo.trip(p, g.nav.destName.value, g.settings.state.value.units, g.nav.rerouting.value))
        }
    }

    override fun onGetTemplate(): Template = NavigationTemplate.Builder()
        .setActionStrip(ActionStrip.Builder().addAction(
            Action.Builder().setIcon(CarManeuvers.icon(Icons.Outlined.Place)).setTitle(carContext.getString(R.string.car_destinations))
                .setOnClickListener { screenManager.push(DestinationsScreen(carContext, g, this)) }.build(),
        ).build())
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
    override fun home() = place(PlaceKind.HOME, R.string.home_place_home)
    override fun work() = place(PlaceKind.WORK, R.string.home_place_work)

    private fun place(kind: PlaceKind, label: Int) {
        lifecycleScope.launch {
            val p = g.db.places().byKind(kind)
            if (p == null) toast(carContext.getString(R.string.home_place_unset_cd, carContext.getString(label)))
            else planTo(LatLon(p.lat, p.lon), p.name)
        }
    }

    /** Plans on the phone, around cameras as the phone does, and starts guidance. */
    fun planTo(dest: LatLon, name: String) {
        planning?.cancel()
        planning = lifecycleScope.launch {
            val me = g.nav.fix.value ?: run { toast(carContext.getString(R.string.home_waiting_gps)); return@launch }
            toast(carContext.getString(R.string.car_planning))
            runCatching {
                val plan = g.routing.plan(listOf(me.pos, dest), g.cameras.loadedIndex(), g.settings.state.value.plan(), me.bearingDeg)
                g.nav.plan.value = plan
                g.nav.option.value = plan.chosen
                g.nav.stops.value = listOf(me.pos, dest)
                g.nav.destName.value = name
                g.nav.mode.value = Mode.PREVIEW
                NavService.send(carContext, NavService.ACTION_NAVIGATE)
            }.onFailure { toast(it.message ?: carContext.getString(R.string.plan_no_route)) }
        }
    }

    private fun toast(t: String) = CarToast.makeText(carContext, t, CarToast.LENGTH_LONG).show()
}

/** Destinations from the car: Home, Work, saved places and recent searches; picking one plans and starts. */
class DestinationsScreen(car: CarContext, private val g: Graph, private val main: CarNavScreen) : Screen(car) {
    private var places: List<Place>? = null

    init {
        lifecycleScope.launch {
            val saved = g.db.places().saved().first()
            val recent = g.db.places().recents().first()
            places = (saved.sortedBy { it.kind.ordinal } + recent).distinctBy { "%.5f,%.5f".format(it.lat, it.lon) }.take(12)
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val b = ListTemplate.Builder().setTitle(carContext.getString(R.string.car_destinations)).setHeaderAction(Action.BACK)
        val list = places
        if (list == null) return b.setLoading(true).build()
        val items = ItemList.Builder().setNoItemsMessage(carContext.getString(R.string.car_no_destinations))
        list.forEach { p ->
            val title = when (p.kind) { PlaceKind.HOME -> carContext.getString(R.string.home_place_home); PlaceKind.WORK -> carContext.getString(R.string.home_place_work); else -> p.name }
            items.addItem(Row.Builder().setTitle(title).apply { if (p.kind == PlaceKind.HOME || p.kind == PlaceKind.WORK) addText(p.name) else p.detail?.let { addText(it) } }
                .setImage(CarIcon.Builder(CarManeuvers.icon(Icons.Outlined.Place).icon!!).build())
                .setOnClickListener { screenManager.pop(); main.planTo(LatLon(p.lat, p.lon), p.name) }.build())
        }
        return b.setSingleList(items.build()).build()
    }
}

/**
 * The instrument cluster: Blindspot's map as a driver's view (heading-up, tilted, the car low and looking
 * ahead, the route and cameras) with its own compact turn readout. The car's native cluster readouts get
 * the trip from the main screen's NavigationManager.
 */
class ClusterScreen(car: CarContext, private val g: Graph) : Screen(car) {
    private val surface = CarMapSurface(car, "cluster") { v, input -> CarMap(g, cluster = true, visible = v, input = input, ops = NoOps) }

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
        override fun home() {}; override fun work() {}; override fun freeDrive() {}
    }
}


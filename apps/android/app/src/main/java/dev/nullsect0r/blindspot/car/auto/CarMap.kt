package dev.nullsect0r.blindspot.car.auto

import android.graphics.Rect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.ui.map.BsMap
import dev.nullsect0r.blindspot.ui.map.MapData
import dev.nullsect0r.blindspot.ui.map.MapMove
import dev.nullsect0r.blindspot.ui.map.RouteLine
import dev.nullsect0r.blindspot.ui.theme.BlindspotTheme

/** What the screen does for the HUD's trip buttons; map controls (zoom, recenter, overview) stay in here. */
interface CarTripOps {
    fun mute()
    fun end()
    fun start()
    fun clear()
    fun freeDrive()
    /** Plan around cameras to a place and start guidance. */
    fun go(lat: Double, lon: Double, name: String)
    /** Android Auto's search screen (dictation any time, keyboard while parked). */
    fun search()
    /** Pick one of the planned route options (Fastest / Fewest cameras / Balanced). */
    fun select(kind: dev.nullsect0r.blindspot.core.avoid.OptionKind)
}

/**
 * Blindspot on a car screen: the phone's map component and, on top, Blindspot's own interface.
 * - Main screen: the whole route with its cameras while navigating (Follow switches to the driver's view);
 *   your position otherwise; drag and pinch to look around, Recenter to come back.
 * - Cluster: a driver's view, heading-up and tilted with the car low, and a compact turn readout.
 */
/**
 * The part of the main screen the map has to itself: the car's visible area minus Blindspot's left column
 * (banner on top, trip panel below), so a fitted route never sits under them.
 */
@Composable
private fun mapArea(visible: Rect?, panel: Rect?, banner: Rect?): Rect? {
    val v = visible ?: return null
    val d = androidx.compose.ui.platform.LocalDensity.current.density * CAR_SCALE
    val gap = (12f * d).toInt()
    val buttonsPx = ((48f + 24f) * d).toInt() // the zoom / recenter column on the right
    val right = v.right - buttonsPx
    val p = panel ?: return Rect(v.left, v.top, right, v.bottom)
    // Beside the left column where there's room (a wide screen), else between the banner and the panel (narrow).
    val leftCol = maxOf(p.right, banner?.right ?: 0)
    return if (right - (leftCol + gap) > v.width() * 0.35f) Rect(leftCol + gap, v.top, right, v.bottom)
    else {
        val top = banner?.let { it.bottom + gap } ?: v.top
        val bottom = maxOf(top + v.height() / 4, p.top - gap)
        Rect(v.left, top, right, bottom)
    }
}

@Composable
fun CarMap(g: Graph, cluster: Boolean, visible: Rect?, input: CarInput, ops: CarTripOps) {
    BlindspotTheme {
        val s by g.settings.state.collectAsState()
        val packs by g.packs.installed.collectAsState()
        val cams by g.cameras.set.collectAsState()
        val mode by g.nav.mode.collectAsState()
        val opt by g.nav.option.collectAsState()
        val stops by g.nav.stops.collectAsState()
        val fix by g.nav.fix.collectAsState()
        val progress by g.nav.progress.collectAsState()
        val alert by g.nav.alert.collectAsState()
        val rerouting by g.nav.rerouting.collectAsState()
        val muted by g.nav.muted.collectAsState()
        val dest by g.nav.destName.collectAsState()
        val plan by g.nav.plan.collectAsState()
        val sats by g.nav.satellites.collectAsState()
        val gpsWaiting by g.nav.gpsWaiting.collectAsState()
        var freeLook by input.freeLook
        // Saved places (Home, Work, named places like "School") then recent searches; nothing that isn't set.
        val saved by g.db.places().saved().collectAsState(emptyList())
        val recent by g.db.places().recents().collectAsState(emptyList())
        val places = remember(saved, recent) {
            (saved.sortedBy { it.kind.ordinal } + recent).distinctBy { "%.4f,%.4f".format(it.lat, it.lon) }.map { p ->
                CarPlace(p.name, if (p.kind == dev.nullsect0r.blindspot.data.PlaceKind.HOME || p.kind == dev.nullsect0r.blindspot.data.PlaceKind.WORK) p.name else p.detail, p.lat, p.lon, p.kind)
            }
        }
        var showPlaces by remember { mutableStateOf(false) }
        var panel by remember { mutableStateOf<Rect?>(null) }
        var banner by remember { mutableStateOf<Rect?>(null) }
        val routing = mode == Mode.NAVIGATING || mode == Mode.ARRIVED || mode == Mode.PREVIEW
        // Main screen: whole route by default while a route is shown; the cluster always follows.
        var overview by remember { mutableStateOf(true) }
        val showOverview = !cluster && routing && (overview || mode == Mode.PREVIEW)
        val follow = !freeLook && !showOverview && fix != null
        var move by remember { mutableStateOf<MapMove?>(null) }
        fun fitRoute() { opt?.route?.points?.takeIf { it.size > 1 }?.let { move = MapMove.Fit(BBox.of(it), paddingDp = 40) } }
        // A new route, a new mode or a new visible area: show the whole route again (unless the driver is looking around).
        LaunchedEffect(showOverview, opt, visible?.width()?.div(200), visible?.height()?.div(200), panel?.height()?.div(40), banner?.bottom?.div(40)) { if (showOverview && !input.userMoved) fitRoute() }
        // A trip starting or ending puts the view back on the car.
        LaunchedEffect(mode) { input.release() }

        Box(Modifier.fillMaxSize()) {
            BsMap(
                MapData(
                    style = s.mapStyle,
                    pmtiles = packs.map { g.packs.file(it.region, "basemap.pmtiles") }.filter { it.exists() },
                    cameras = cams.cameras, zones = s.zones(), showCameras = s.showCameras, showCones = s.showCones,
                    routes = opt?.takeIf { routing }?.let { listOf(RouteLine(it.kind, it.route.points, true)) } ?: emptyList(),
                    routeCameraIds = opt?.takeIf { routing }?.hits?.map { it.camera.id }?.toSet() ?: emptySet(),
                    stops = if (routing) stops.drop(1) else emptyList(),
                    me = fix, follow = follow,
                    sightings = dev.nullsect0r.blindspot.ghostkit.GhostKitLink.sightings.collectAsStateWithLifecycle().value,
                    followTilt = if (cluster) 60.0 else 45.0,
                    visible = if (cluster) visible else mapArea(visible, panel, banner),
                    puckScale = 1.6f,
                ),
                move, Modifier.fillMaxSize(), textureMode = true, scale = CAR_SCALE,
                onMap = { input.map = it },
                followAllowed = { !input.userMoved },
            )
            val st = CarHudState(
                mode = mode, progress = progress, option = opt, destName = dest, alert = alert, rerouting = rerouting, muted = muted,
                units = s.units, camerasWithinMile = fix?.let { f -> cams.index.camerasNear(f.pos, 1609.0).size } ?: 0,
                following = (follow || showOverview) && !freeLook, overview = showOverview,
                places = places, showPlaces = showPlaces,
                options = plan?.options ?: emptyList(),
                noFix = fix == null || gpsWaiting, satellites = sats, noPacks = packs.isEmpty(), speedMps = fix?.speedMps,
            )
            // Blindspot's interface, scaled for a screen read at arm's length.
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * (if (cluster) CLUSTER_SCALE else CAR_SCALE), d.fontScale)) {
            if (cluster) ClusterHud(st, visible)
            else CarHud(st, visible, onPanel = { if (it != panel) panel = it }, onBanner = { if (it != banner) banner = it }, act = object : CarHudActions {
                override fun mute() = ops.mute()
                override fun end() = ops.end()
                override fun start() = ops.start()
                override fun clear() = ops.clear()
                override fun freeDrive() = ops.freeDrive()
                override fun zoom(delta: Double) { input.userMoved = true; freeLook = true; move = MapMove.ZoomBy(delta) }
                override fun recenter() { input.release(); if (showOverview) fitRoute() }
                override fun toggleOverview() { overview = !overview; input.release(); if (overview) fitRoute() }
                override fun toggleDestinations() { showPlaces = !showPlaces }
                override fun go(p: CarPlace) { showPlaces = false; ops.go(p.lat, p.lon, p.title) }
                override fun search() { showPlaces = false; ops.search() }
                override fun select(kind: dev.nullsect0r.blindspot.core.avoid.OptionKind) = ops.select(kind)
            })
            }
        }
    }
}

/** Car screens are read from further away than a phone: map and interface drawn this much larger. */
const val CAR_SCALE = 1.45f
/** The cluster is small and close to the driver's eye line: a smaller interface there. */
const val CLUSTER_SCALE = 1.1f

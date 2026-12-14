package dev.nullsect0r.blindspot.car.auto

import android.graphics.Rect
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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

/**
 * Blindspot's map on a car screen, built like the phone's navigation map.
 * - Main screen: the whole route with its cameras while navigating (the overview); your position otherwise.
 * - Cluster: a driver's view: heading-up, tilted, the car low on the screen looking ahead, the route and cameras.
 */
@Composable
fun CarMap(g: Graph, cluster: Boolean, visible: Rect?) {
    BlindspotTheme {
        val s by g.settings.state.collectAsState()
        val packs by g.packs.installed.collectAsState()
        val cams by g.cameras.set.collectAsState()
        val mode by g.nav.mode.collectAsState()
        val opt by g.nav.option.collectAsState()
        val stops by g.nav.stops.collectAsState()
        val fix by g.nav.fix.collectAsState()
        val routing = mode == Mode.NAVIGATING || mode == Mode.ARRIVED || mode == Mode.PREVIEW
        // The cluster always follows the car; the main screen follows in free drive and before a trip.
        val follow = cluster || (!routing && fix != null)
        var move by remember { mutableStateOf<MapMove?>(null) }
        // Main screen while routing: fit the whole route into the part of the screen the car leaves visible.
        LaunchedEffect(cluster, routing, opt, visible) {
            if (cluster || !routing) return@LaunchedEffect
            val pts = opt?.route?.points?.takeIf { it.size > 1 } ?: return@LaunchedEffect
            move = MapMove.Fit(BBox(pts.minOf { it.lon }, pts.minOf { it.lat }, pts.maxOf { it.lon }, pts.maxOf { it.lat }), paddingDp = 40)
        }
        BsMap(
            MapData(
                style = s.mapStyle,
                pmtiles = packs.map { g.packs.file(it.region, "basemap.pmtiles") }.filter { it.exists() },
                cameras = cams.cameras, zones = s.zones(), showCameras = s.showCameras, showCones = s.showCones,
                routes = opt?.takeIf { routing }?.let { listOf(RouteLine(it.kind, it.route.points, true)) } ?: emptyList(),
                routeCameraIds = opt?.takeIf { routing }?.hits?.map { it.camera.id }?.toSet() ?: emptySet(),
                stops = if (routing) stops.drop(1) else emptyList(),
                me = fix, follow = follow,
                followTilt = if (cluster) 60.0 else 45.0,
                visible = visible,
                puckScale = 2.2f,
            ),
            move, Modifier.fillMaxSize(), textureMode = true,
        )
    }
}

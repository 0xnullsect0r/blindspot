package dev.nullsect0r.blindspot.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.Polyline
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.data.Trip
import dev.nullsect0r.blindspot.data.TripCamera
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.map.BsMap
import dev.nullsect0r.blindspot.ui.map.MapData
import dev.nullsect0r.blindspot.ui.map.MapMove
import dev.nullsect0r.blindspot.ui.map.RouteLine
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Trips & exposure (FlockHopper Pro's "pattern of life", free here): when and where cameras
 * recorded you, from the encrypted log on this phone. Export or delete it all at any time.
 */
@Composable
fun TripsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val scope = rememberCoroutineScope()
    val trips by g.db.trips().all().collectAsStateWithLifecycle(emptyList())
    val allCams by g.db.trips().allCameras().collectAsStateWithLifecycle(emptyList())
    val s by g.settings.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf<Trip?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

    open?.let { t -> TripDetail(t, onBack = { open = null }); return }

    Screen("Trips & exposure", onBack) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    if (!s.tripLogOn) Banner("The trip log is off. Turn it on in Settings to see your exposure here.", Icons.Outlined.PauseCircleOutline)
                    Text("Encrypted on this phone, deleted after ${s.tripRetentionDays} days. Never uploaded.", style = Type.small, color = Tokens.label)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Readout("Trips", trips.size.toString())
                        Readout("Cameras passed", allCams.size.toString())
                        Readout("Distinct", allCams.map { it.cameraId }.toSet().size.toString())
                    }
                    if (allCams.isNotEmpty()) {
                        LabelRule("Most often")
                        allCams.groupBy { it.cameraId }.entries.sortedByDescending { it.value.size }.take(5).forEach { (_, v) ->
                            val c = v.first()
                            ListRow((c.brand ?: "Camera") + (c.operator?.let { " · $it" } ?: ""), subtitle = "${v.size} times · last ${df.format(Date(v.maxOf { it.passedAt }))}", icon = Icons.Outlined.Videocam, iconTint = Tokens.danger)
                            Rule()
                        }
                        LabelRule("By hour of day")
                        HourStrip(allCams)
                    }
                }
            }
            if (trips.isEmpty()) item { StateView(Icons.Outlined.Timeline, "No trips yet", "Drives you navigate or free-drive with Blindspot appear here, with every camera whose view you passed through.") }
            item { if (trips.isNotEmpty()) LabelRule("Trips", Modifier.padding(horizontal = 16.dp)) }
            items(trips, key = { it.id }) { t ->
                ListRow(t.title ?: if (t.mode == "freedrive") "Free drive" else "Navigation",
                    subtitle = df.format(Date(t.startedAt)) + " · " + Format.distance(t.distanceM, s.units) + " · ${t.cameras} camera" + if (t.cameras == 1) "" else "s",
                    icon = if (t.cameras > 0) Icons.Outlined.Videocam else Icons.Outlined.CheckCircleOutline, iconTint = if (t.cameras > 0) Tokens.danger else Tokens.paper,
                    onClick = { open = t })
                Rule()
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    BsButton("Export (GeoJSON)", { exportAll(ctx, trips, allCams) }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.IosShare)
                    Spacer(Modifier.height(8.dp))
                    if (!confirm) BsButton("Delete everything", { confirm = true }, Modifier.fillMaxWidth(), kind = ButtonKind.DANGER, icon = Icons.Outlined.DeleteForever)
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BsButton("Delete all trips", { scope.launch { g.db.trips().deleteAllTrips(); g.db.trips().deleteAllCameras(); confirm = false } }, Modifier.weight(1f), kind = ButtonKind.DANGER)
                        BsButton("Cancel", { confirm = false }, Modifier.weight(1f), kind = ButtonKind.GHOST)
                    }
                }
            }
        }
    }
}

@Composable
private fun HourStrip(cams: List<TripCamera>) {
    val cal = java.util.Calendar.getInstance()
    val byHour = IntArray(24).also { a -> cams.forEach { cal.timeInMillis = it.passedAt; a[cal.get(java.util.Calendar.HOUR_OF_DAY)]++ } }
    val max = byHour.maxOrNull()?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = androidx.compose.ui.Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        byHour.forEachIndexed { h, n ->
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxHeight(n.toFloat() / max).background(if (n > 0) Tokens.paper else Tokens.line))
        }
    }
    Row { Text("00", style = Type.label, color = Tokens.label, modifier = Modifier.weight(1f)); Text("12", style = Type.label, color = Tokens.label, modifier = Modifier.weight(1f)); Text("23", style = Type.label, color = Tokens.label) }
}

@Composable
private fun TripDetail(t: Trip, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val s by g.settings.state.collectAsStateWithLifecycle()
    val packs by g.packs.installed.collectAsStateWithLifecycle()
    var cams by remember { mutableStateOf<List<TripCamera>>(emptyList()) }
    LaunchedEffect(t.id) { cams = g.db.trips().cameras(t.id) }
    val track = remember(t.track) { runCatching { Polyline.decode(t.track) }.getOrDefault(emptyList()) }
    val df = DateFormat.getTimeInstance(DateFormat.SHORT)
    Screen(t.title ?: "Trip", onBack) {
        if (track.size >= 2) BsMap(
            MapData(style = s.mapStyle, pmtiles = packs.map { g.packs.file(it.region, "basemap.pmtiles") }.filter { it.exists() },
                cameras = cams.map { Camera(it.cameraId, LatLon(it.lat, it.lon), brand = it.brand) }, showCones = false,
                routes = listOf(RouteLine(OptionKind.FASTEST, track, true)), routeCameraIds = cams.map { it.cameraId }.toSet()),
            MapMove.Fit(BBox.of(track), bottomDp = 40), Modifier.fillMaxWidth().height(280.dp),
        )
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Readout("Distance", Format.distance(t.distanceM, s.units))
                Readout("Cameras", cams.size.toString(), valueColor = if (cams.isEmpty()) Tokens.bone else Tokens.danger)
            }
            LabelRule("Timeline")
            if (cams.isEmpty()) Text("No camera recorded you on this trip.", style = Type.body, color = Tokens.paper)
            cams.forEach { c -> ListRow((c.brand ?: "Camera") + (c.operator?.let { " · $it" } ?: ""), subtitle = df.format(Date(c.passedAt)) + " · " + Format.coords(c.lat, c.lon), icon = Icons.Outlined.Videocam, iconTint = Tokens.danger); Rule() }
        }
    }
}

private fun exportAll(ctx: android.content.Context, trips: List<Trip>, cams: List<TripCamera>) {
    val feats = cams.joinToString(",") { c ->
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[${c.lon},${c.lat}]},"properties":{"camera":"${c.cameraId}","trip":${c.tripId},"passed_at":${c.passedAt},"brand":${c.brand?.let { "\"" + it.replace("\"", "") + "\"" } ?: "null"}}}"""
    }
    val f = java.io.File(ctx.cacheDir, "share/blindspot-exposure.geojson").apply { parentFile?.mkdirs() }
    f.writeText("""{"type":"FeatureCollection","trips":${trips.size},"features":[$feats]}""")
    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/geo+json")
        .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Export exposure log"))
}

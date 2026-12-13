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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.R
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

    Screen(stringResource(R.string.trips_title), onBack) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    if (!s.tripLogOn) Banner(stringResource(R.string.trips_log_off), Icons.Outlined.PauseCircleOutline)
                    Text(pluralStringResource(R.plurals.trips_retention, s.tripRetentionDays, s.tripRetentionDays), style = Type.small, color = Tokens.label)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Readout(stringResource(R.string.trips_readout_trips), trips.size.toString())
                        Readout(stringResource(R.string.trips_readout_passed), allCams.size.toString())
                        Readout(stringResource(R.string.trips_readout_distinct), allCams.map { it.cameraId }.toSet().size.toString())
                    }
                    if (allCams.isNotEmpty()) {
                        LabelRule(stringResource(R.string.trips_most_often))
                        allCams.groupBy { it.cameraId }.entries.sortedByDescending { it.value.size }.take(5).forEach { (_, v) ->
                            val c = v.first()
                            ListRow((c.brand ?: stringResource(R.string.trips_camera)) + (c.operator?.let { " · $it" } ?: ""), subtitle = pluralStringResource(R.plurals.trips_times_last, v.size, v.size, df.format(Date(v.maxOf { it.passedAt }))), icon = Icons.Outlined.Videocam, iconTint = Tokens.danger)
                            Rule()
                        }
                        LabelRule(stringResource(R.string.trips_by_hour))
                        HourStrip(allCams)
                    }
                }
            }
            if (trips.isEmpty()) item { StateView(Icons.Outlined.Timeline, stringResource(R.string.trips_empty_title), stringResource(R.string.trips_empty_body)) }
            item { if (trips.isNotEmpty()) LabelRule(stringResource(R.string.trips_section), Modifier.padding(horizontal = 16.dp)) }
            items(trips, key = { it.id }) { t ->
                ListRow(t.title ?: if (t.mode == "freedrive") stringResource(R.string.free_drive) else stringResource(R.string.trips_navigation),
                    subtitle = df.format(Date(t.startedAt)) + " · " + Format.distance(t.distanceM, s.units) + " · " + pluralStringResource(R.plurals.trips_cameras, t.cameras, t.cameras),
                    icon = if (t.cameras > 0) Icons.Outlined.Videocam else Icons.Outlined.CheckCircleOutline, iconTint = if (t.cameras > 0) Tokens.danger else Tokens.paper,
                    onClick = { open = t })
                Rule()
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    BsButton(stringResource(R.string.trips_export), { exportAll(ctx, trips, allCams) }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.IosShare)
                    Spacer(Modifier.height(8.dp))
                    if (!confirm) BsButton(stringResource(R.string.trips_delete_everything), { confirm = true }, Modifier.fillMaxWidth(), kind = ButtonKind.DANGER, icon = Icons.Outlined.DeleteForever)
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BsButton(stringResource(R.string.trips_delete_all), { scope.launch { g.db.trips().deleteAllTrips(); g.db.trips().deleteAllCameras(); confirm = false } }, Modifier.weight(1f), kind = ButtonKind.DANGER)
                        BsButton(stringResource(R.string.common_cancel), { confirm = false }, Modifier.weight(1f), kind = ButtonKind.GHOST)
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
    Screen(t.title ?: stringResource(R.string.trips_trip), onBack) {
        if (track.size >= 2) BsMap(
            MapData(style = s.mapStyle, pmtiles = packs.map { g.packs.file(it.region, "basemap.pmtiles") }.filter { it.exists() },
                cameras = cams.map { Camera(it.cameraId, LatLon(it.lat, it.lon), brand = it.brand) }, showCones = false,
                routes = listOf(RouteLine(OptionKind.FASTEST, track, true)), routeCameraIds = cams.map { it.cameraId }.toSet()),
            MapMove.Fit(BBox.of(track), bottomDp = 40), Modifier.fillMaxWidth().height(280.dp),
        )
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Readout(stringResource(R.string.trips_readout_distance), Format.distance(t.distanceM, s.units))
                Readout(stringResource(R.string.trips_readout_cameras), cams.size.toString(), valueColor = if (cams.isEmpty()) Tokens.bone else Tokens.danger)
            }
            LabelRule(stringResource(R.string.trips_timeline))
            if (cams.isEmpty()) Text(stringResource(R.string.trips_no_camera), style = Type.body, color = Tokens.paper)
            cams.forEach { c -> ListRow((c.brand ?: stringResource(R.string.trips_camera)) + (c.operator?.let { " · $it" } ?: ""), subtitle = df.format(Date(c.passedAt)) + " · " + Format.coords(c.lat, c.lon), icon = Icons.Outlined.Videocam, iconTint = Tokens.danger); Rule() }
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
        .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), ctx.getString(R.string.trips_export_chooser)))
}

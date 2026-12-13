package dev.nullsect0r.blindspot.ui.cameras

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import dev.nullsect0r.blindspot.cameras.toCamera
import dev.nullsect0r.blindspot.core.feed.CameraFeed
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.model.CameraSource
import dev.nullsect0r.blindspot.data.WatchedArea
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.Routes
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private enum class Tab { LAYERS, MINE, WATCH, ZIP }

/** Cameras: layers, filters, sources, import, my marks, watched areas and their change log, ZIP lookup. */
@Composable
fun CamerasScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val scope = rememberCoroutineScope()
    val s by g.settings.state.collectAsStateWithLifecycle()
    val set by g.cameras.set.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(Tab.LAYERS) }
    var msg by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            msg = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                    val n = g.cameras.importFeed(uri.lastPathSegment?.substringAfterLast('/') ?: "feed", text)
                    "Imported $n cameras."
                }.getOrElse { "That file isn't a camera feed: ${it.message}" }
            }
        }
    }

    Screen("Cameras", onBack) {
        Segmented(listOf(Tab.LAYERS to "Layers", Tab.MINE to "My marks", Tab.WATCH to "Watch", Tab.ZIP to "ZIP"), tab, { tab = it }, Modifier.padding(16.dp))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            msg?.let { Banner(it, Icons.Outlined.Info, Modifier.padding(horizontal = 16.dp)) }
            when (tab) {
                Tab.LAYERS -> {
                    Text("${set.cameras.size} cameras on this phone", style = Type.num(16.sp), color = Tokens.bone, modifier = Modifier.padding(horizontal = 16.dp))
                    LabelRule("Map layers", Modifier.padding(horizontal = 16.dp))
                    ToggleRow("Cameras", s.showCameras, { v -> scope.launch { g.settings.update { it.copy(showCameras = v) } } }, icon = Icons.Outlined.Videocam)
                    ToggleRow("Camera cones", s.showCones, { v -> scope.launch { g.settings.update { it.copy(showCones = v) } } }, subtitle = "What each camera can see, from zoom 12", icon = Icons.Outlined.Visibility)
                    ToggleRow("Route", s.showRoute, { v -> scope.launch { g.settings.update { it.copy(showRoute = v) } } }, icon = Icons.Outlined.Route)
                    LabelRule("Sources", Modifier.padding(horizontal = 16.dp))
                    CameraSource.entries.forEach { src ->
                        val n = set.cameras.count { src in it.sources }
                        ToggleRow(sourceName(src) + " · $n", src.wire !in s.hiddenSources, { on ->
                            scope.launch { g.settings.update { it.copy(hiddenSources = if (on) it.hiddenSources - src.wire else it.hiddenSources + src.wire) } }
                        })
                    }
                    BsButton("Import a feed file", { importer.launch(arrayOf("application/geo+json", "application/json", "*/*")) }, Modifier.padding(16.dp).fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.FileOpen)
                    Text("Feeds in the Blindspot camera format (Ghost Kit publishes one) are merged with OSM: cameras within 20 m facing the same way count once.", style = Type.small, color = Tokens.label, modifier = Modifier.padding(horizontal = 16.dp))
                    if (set.brands.isNotEmpty()) {
                        LabelRule("Brands", Modifier.padding(horizontal = 16.dp))
                        set.brands.take(25).forEach { b ->
                            ToggleRow(b + " · " + set.cameras.count { it.brand == b }, b !in s.hiddenBrands, { on ->
                                scope.launch { g.settings.update { it.copy(hiddenBrands = if (on) it.hiddenBrands - b else it.hiddenBrands + b) } }
                            })
                        }
                    }
                    if (set.operators.isNotEmpty()) {
                        LabelRule("Operators", Modifier.padding(horizontal = 16.dp))
                        set.operators.take(40).forEach { o ->
                            ToggleRow(o + " · " + set.cameras.count { it.operator == o }, o !in s.hiddenOperators, { on ->
                                scope.launch { g.settings.update { it.copy(hiddenOperators = if (on) it.hiddenOperators - o else it.hiddenOperators + o) } }
                            })
                        }
                    }
                    Text("Filters change what the map shows. Routing always avoids every camera.", style = Type.small, color = Tokens.label, modifier = Modifier.padding(16.dp))
                }
                Tab.MINE -> {
                    val mine by g.db.cameras().userCameras().collectAsStateWithLifecycle(emptyList())
                    val edits by g.db.cameras().edits().collectAsStateWithLifecycle(emptyList())
                    if (mine.isEmpty()) StateView(Icons.Outlined.AddAPhoto, "No marks yet", "Long-press the map, then Mark camera, to add one you've seen. Marks stay on this phone until you submit them to OpenStreetMap.")
                    mine.forEach { u ->
                        ListRow(u.brand ?: "Camera", subtitle = Format.coords(u.lat, u.lon) + " · " + when (u.osmState) { "queued" -> "waiting to upload"; "submitted" -> "on OpenStreetMap"; else -> "on this phone" },
                            icon = Icons.Outlined.Videocam, iconTint = Tokens.paper, onClick = { go(Routes.osmEdit(u.id)) }) {
                            BsIconButton(Icons.Outlined.DeleteOutline, "Delete mark", { scope.launch { g.db.cameras().deleteUser(u.id); g.cameras.reload() } }, filled = false, tint = Tokens.label)
                        }
                        Rule()
                    }
                    if (mine.isNotEmpty()) BsButton("Export my marks", {
                        val f = java.io.File(ctx.cacheDir, "share/blindspot-marks.geojson").apply { parentFile?.mkdirs() }
                        f.writeText(CameraFeed.write(mine.map { it.toCamera() }))
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/geo+json")
                            .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Export marks"))
                    }, Modifier.padding(16.dp).fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.IosShare)
                    if (edits.isNotEmpty()) {
                        LabelRule("OpenStreetMap edits", Modifier.padding(horizontal = 16.dp))
                        edits.forEach { e -> ListRow("${e.kind.replaceFirstChar { it.uppercase() }} camera", subtitle = e.state + (e.error?.let { " · $it" } ?: ""), icon = Icons.Outlined.Upload); Rule() }
                    }
                }
                Tab.WATCH -> WatchTab()
                Tab.ZIP -> ZipTab()
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun WatchTab() {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val scope = rememberCoroutineScope()
    val areas by g.db.cameras().areas().collectAsStateWithLifecycle(emptyList())
    val changes by g.db.cameras().changes().collectAsStateWithLifecycle(emptyList())
    val s by g.settings.state.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("Get a notification when a camera is added or removed near a place. Checked on the phone after each camera refresh.", style = Type.body, color = Tokens.paper)
        Spacer(Modifier.height(12.dp))
        val saved by g.db.places().saved().collectAsStateWithLifecycle(emptyList())
        if (saved.isEmpty()) Text("Save a place (Home, Work or a pin) first, then watch it here.", style = Type.small, color = Tokens.label)
        saved.filter { p -> areas.none { Geo.distance(dev.nullsect0r.blindspot.core.geo.LatLon(it.lat, it.lon), dev.nullsect0r.blindspot.core.geo.LatLon(p.lat, p.lon)) < 50 } }.forEach { p ->
            ListRow(p.name, subtitle = "Watch within " + Format.distance(1609.0, s.units), icon = Icons.Outlined.AddCircleOutline, onClick = {
                scope.launch { g.db.cameras().upsertArea(WatchedArea(name = p.name, lat = p.lat, lon = p.lon, radiusM = 1609.0)); g.watched.check() }
            })
            Rule()
        }
        if (areas.isNotEmpty()) LabelRule("Watching")
        areas.forEach { a ->
            ListRow(a.name, subtitle = "${a.known.split(',').count { it.isNotBlank() }} cameras within " + Format.distance(a.radiusM, s.units), icon = Icons.Outlined.Visibility) {
                BsIconButton(Icons.Outlined.Close, "Stop watching ${a.name}", { scope.launch { g.db.cameras().deleteArea(a.id) } }, filled = false, tint = Tokens.label)
            }
            Rule()
        }
        LabelRule("Change log")
        if (changes.isEmpty()) Text("No changes yet.", style = Type.small, color = Tokens.label)
        val df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        changes.forEach { c ->
            ListRow((if (c.added) "Added: " else "Removed: ") + (c.brand ?: "camera"), subtitle = areas.firstOrNull { it.id == c.areaId }?.name.orEmpty() + " · " + df.format(Date(c.at)),
                icon = if (c.added) Icons.Outlined.AddCircleOutline else Icons.Outlined.RemoveCircleOutline, iconTint = if (c.added) Tokens.danger else Tokens.paper)
            Rule()
        }
        if (name.isNotEmpty()) Unit
    }
}

/** FlockHopper's ZIP lookup: cameras within 10 miles of a ZIP code, offline. */
@Composable
private fun ZipTab() {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val s by g.settings.state.collectAsStateWithLifecycle()
    val set by g.cameras.set.collectAsStateWithLifecycle()
    var zip by remember { mutableStateOf("") }
    val centre = remember(zip) { if (zip.length == 5) g.search.zipCentre(zip) else null }
    Column(Modifier.padding(horizontal = 16.dp)) {
        BsTextField(zip, { zip = it.filter(Char::isDigit).take(5) }, label = "ZIP code", placeholder = "97128", leading = Icons.Outlined.Markunread)
        Spacer(Modifier.height(12.dp))
        if (zip.length == 5 && centre == null) Text("Unknown ZIP, or no region installed yet.", style = Type.small, color = Tokens.label)
        if (centre != null) {
            val near = set.index.camerasNear(centre, 16_093.0).sortedBy { Geo.distance(centre, it.pos) }
            Text("${near.size} camera${if (near.size == 1) "" else "s"} within 10 miles of $zip", style = Type.h3, color = Tokens.bone)
            val brands = near.groupingBy { it.brand ?: "Unknown" }.eachCount().entries.sortedByDescending { it.value }
            brands.take(6).forEach { (b, n) -> Row(Modifier.padding(vertical = 4.dp)) { Text(b, style = Type.body, color = Tokens.paper, modifier = Modifier.weight(1f)); Text("$n", style = Type.num(15.sp), color = Tokens.bone) } }
            LabelRule("Nearest")
            near.take(20).forEach { c -> ListRow(c.brand ?: "Camera", subtitle = Format.distance(Geo.distance(centre, c.pos), s.units) + (c.operator?.let { " · $it" } ?: ""), icon = Icons.Outlined.Videocam, iconTint = Tokens.danger); Rule() }
        }
    }
}

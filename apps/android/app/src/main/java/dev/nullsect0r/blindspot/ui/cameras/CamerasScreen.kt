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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.R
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
    val res = androidx.compose.ui.platform.LocalResources.current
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
                    res.getQuantityString(R.plurals.cameras_imported, n, n)
                }.getOrElse { res.getString(R.string.cameras_import_failed, it.message ?: "") }
            }
        }
    }

    Screen(stringResource(R.string.cameras_title), onBack) {
        Segmented(listOf(Tab.LAYERS to stringResource(R.string.cameras_tab_layers), Tab.MINE to stringResource(R.string.cameras_tab_mine), Tab.WATCH to stringResource(R.string.cameras_tab_watch), Tab.ZIP to stringResource(R.string.cameras_tab_zip)), tab, { tab = it }, Modifier.padding(16.dp))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            msg?.let { Banner(it, Icons.Outlined.Info, Modifier.padding(horizontal = 16.dp)) }
            when (tab) {
                Tab.LAYERS -> {
                    Text(pluralStringResource(R.plurals.cameras_on_phone, set.cameras.size, set.cameras.size), style = Type.num(16.sp), color = Tokens.bone, modifier = Modifier.padding(horizontal = 16.dp))
                    LabelRule(stringResource(R.string.cameras_map_layers), Modifier.padding(horizontal = 16.dp))
                    ToggleRow(stringResource(R.string.cameras_layer_cameras), s.showCameras, { v -> scope.launch { g.settings.update { it.copy(showCameras = v) } } }, icon = Icons.Outlined.Videocam)
                    ToggleRow(stringResource(R.string.cameras_layer_cones), s.showCones, { v -> scope.launch { g.settings.update { it.copy(showCones = v) } } }, subtitle = stringResource(R.string.cameras_layer_cones_sub), icon = Icons.Outlined.Visibility)
                    ToggleRow(stringResource(R.string.cameras_layer_route), s.showRoute, { v -> scope.launch { g.settings.update { it.copy(showRoute = v) } } }, icon = Icons.Outlined.Route)
                    LabelRule(stringResource(R.string.cameras_sources), Modifier.padding(horizontal = 16.dp))
                    CameraSource.entries.forEach { src ->
                        val n = set.cameras.count { src in it.sources }
                        ToggleRow(sourceName(src) + " · $n", src.wire !in s.hiddenSources, { on ->
                            scope.launch { g.settings.update { it.copy(hiddenSources = if (on) it.hiddenSources - src.wire else it.hiddenSources + src.wire) } }
                        })
                    }
                    BsButton(stringResource(R.string.cameras_import_feed), { importer.launch(arrayOf("application/geo+json", "application/json", "*/*")) }, Modifier.padding(16.dp).fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.FileOpen)
                    Text(stringResource(R.string.cameras_import_note), style = Type.small, color = Tokens.label, modifier = Modifier.padding(horizontal = 16.dp))
                    if (set.brands.isNotEmpty()) {
                        LabelRule(stringResource(R.string.cameras_brands), Modifier.padding(horizontal = 16.dp))
                        set.brands.take(25).forEach { b ->
                            ToggleRow(b + " · " + set.cameras.count { it.brand == b }, b !in s.hiddenBrands, { on ->
                                scope.launch { g.settings.update { it.copy(hiddenBrands = if (on) it.hiddenBrands - b else it.hiddenBrands + b) } }
                            })
                        }
                    }
                    if (set.operators.isNotEmpty()) {
                        LabelRule(stringResource(R.string.cameras_operators), Modifier.padding(horizontal = 16.dp))
                        set.operators.take(40).forEach { o ->
                            ToggleRow(o + " · " + set.cameras.count { it.operator == o }, o !in s.hiddenOperators, { on ->
                                scope.launch { g.settings.update { it.copy(hiddenOperators = if (on) it.hiddenOperators - o else it.hiddenOperators + o) } }
                            })
                        }
                    }
                    Text(stringResource(R.string.cameras_filters_note), style = Type.small, color = Tokens.label, modifier = Modifier.padding(16.dp))
                }
                Tab.MINE -> {
                    val mine by g.db.cameras().userCameras().collectAsStateWithLifecycle(emptyList())
                    val edits by g.db.cameras().edits().collectAsStateWithLifecycle(emptyList())
                    if (mine.isEmpty()) StateView(Icons.Outlined.AddAPhoto, stringResource(R.string.cameras_no_marks_title), stringResource(R.string.cameras_no_marks_body))
                    mine.forEach { u ->
                        ListRow(u.brand ?: stringResource(R.string.cameras_camera), subtitle = Format.coords(u.lat, u.lon) + " · " + when (u.osmState) { "queued" -> stringResource(R.string.cameras_mark_queued); "submitted" -> stringResource(R.string.cameras_mark_submitted); else -> stringResource(R.string.cameras_mark_local) },
                            icon = Icons.Outlined.Videocam, iconTint = Tokens.paper, onClick = { go(Routes.osmEdit(u.id)) }) {
                            BsIconButton(Icons.Outlined.DeleteOutline, stringResource(R.string.cameras_delete_mark), { scope.launch { g.db.cameras().deleteUser(u.id); g.cameras.reload() } }, filled = false, tint = Tokens.label)
                        }
                        Rule()
                    }
                    if (mine.isNotEmpty()) BsButton(stringResource(R.string.cameras_export_marks), {
                        val f = java.io.File(ctx.cacheDir, "share/blindspot-marks.geojson").apply { parentFile?.mkdirs() }
                        f.writeText(CameraFeed.write(mine.map { it.toCamera() }))
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/geo+json")
                            .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), res.getString(R.string.cameras_export_marks_chooser)))
                    }, Modifier.padding(16.dp).fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.IosShare)
                    if (edits.isNotEmpty()) {
                        LabelRule(stringResource(R.string.cameras_osm_edits), Modifier.padding(horizontal = 16.dp))
                        edits.forEach { e -> ListRow(editKindLabel(e.kind), subtitle = editStateLabel(e.state) + (e.error?.let { " · $it" } ?: ""), icon = Icons.Outlined.Upload); Rule() }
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
    // Notifications are asked for here, when they're needed (onboarding asks too, but may have been declined).
    fun notifyAllowed() = android.os.Build.VERSION.SDK_INT < 33 ||
        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var canNotify by remember { mutableStateOf(notifyAllowed()) }
    val askNotify = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { canNotify = it }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) canNotify = notifyAllowed() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.cameras_watch_intro), style = Type.body, color = Tokens.paper)
        if (areas.isNotEmpty() && !canNotify) {
            Spacer(Modifier.height(8.dp))
            Banner(stringResource(R.string.cameras_watch_notify_off), Icons.Outlined.NotificationsOff, action = stringResource(R.string.cameras_watch_notify_allow),
                onAction = {
                    // The app's notification settings: works even after "Don't ask again".
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                })
        }
        Spacer(Modifier.height(12.dp))
        val saved by g.db.places().saved().collectAsStateWithLifecycle(emptyList())
        if (saved.isEmpty()) Text(stringResource(R.string.cameras_watch_no_places), style = Type.small, color = Tokens.label)
        saved.filter { p -> areas.none { Geo.distance(dev.nullsect0r.blindspot.core.geo.LatLon(it.lat, it.lon), dev.nullsect0r.blindspot.core.geo.LatLon(p.lat, p.lon)) < 50 } }.forEach { p ->
            ListRow(p.name, subtitle = stringResource(R.string.cameras_watch_within, Format.distance(1609.0, s.units)), icon = Icons.Outlined.AddCircleOutline, onClick = {
                if (!canNotify && android.os.Build.VERSION.SDK_INT >= 33) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                scope.launch { g.db.cameras().upsertArea(WatchedArea(name = p.name, lat = p.lat, lon = p.lon, radiusM = 1609.0)); g.watched.check() }
            })
            Rule()
        }
        if (areas.isNotEmpty()) LabelRule(stringResource(R.string.cameras_watching))
        areas.forEach { a ->
            val known = a.known.split(',').count { it.isNotBlank() }
            ListRow(a.name, subtitle = pluralStringResource(R.plurals.cameras_watch_count, known, known, Format.distance(a.radiusM, s.units)), icon = Icons.Outlined.Visibility) {
                BsIconButton(Icons.Outlined.Close, stringResource(R.string.cameras_stop_watching, a.name), { scope.launch { g.db.cameras().deleteArea(a.id) } }, filled = false, tint = Tokens.label)
            }
            Rule()
        }
        LabelRule(stringResource(R.string.cameras_change_log))
        if (changes.isEmpty()) Text(stringResource(R.string.cameras_no_changes), style = Type.small, color = Tokens.label)
        val df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        changes.forEach { c ->
            ListRow(stringResource(if (c.added) R.string.cameras_change_added else R.string.cameras_change_removed, c.brand ?: stringResource(R.string.cameras_camera_lower)), subtitle = areas.firstOrNull { it.id == c.areaId }?.name.orEmpty() + " · " + df.format(Date(c.at)),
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
        BsTextField(zip, { zip = it.filter(Char::isDigit).take(5) }, label = stringResource(R.string.cameras_zip_label), placeholder = "97128", leading = Icons.Outlined.Markunread)
        Spacer(Modifier.height(12.dp))
        if (zip.length == 5 && centre == null) Text(stringResource(R.string.cameras_zip_unknown), style = Type.small, color = Tokens.label)
        if (centre != null) {
            val near = set.index.camerasNear(centre, 16_093.0).sortedBy { Geo.distance(centre, it.pos) }
            Text(pluralStringResource(R.plurals.cameras_zip_count, near.size, near.size, zip), style = Type.h3, color = Tokens.bone)
            val unknown = stringResource(R.string.cameras_unknown)
            val brands = near.groupingBy { it.brand ?: unknown }.eachCount().entries.sortedByDescending { it.value }
            brands.take(6).forEach { (b, n) -> Row(Modifier.padding(vertical = 4.dp)) { Text(b, style = Type.body, color = Tokens.paper, modifier = Modifier.weight(1f)); Text("$n", style = Type.num(15.sp), color = Tokens.bone) } }
            LabelRule(stringResource(R.string.cameras_nearest))
            near.take(20).forEach { c -> ListRow(c.brand ?: stringResource(R.string.cameras_camera), subtitle = Format.distance(Geo.distance(centre, c.pos), s.units) + (c.operator?.let { " · $it" } ?: ""), icon = Icons.Outlined.Videocam, iconTint = Tokens.danger); Rule() }
        }
    }
}

@Composable
private fun editKindLabel(kind: String) = when (kind) {
    "add" -> stringResource(R.string.cameras_edit_add)
    "fix" -> stringResource(R.string.cameras_edit_fix)
    "delete" -> stringResource(R.string.cameras_edit_delete)
    else -> kind
}

@Composable
private fun editStateLabel(state: String) = when (state) {
    "queued" -> stringResource(R.string.cameras_edit_state_queued)
    "uploading" -> stringResource(R.string.cameras_edit_state_uploading)
    "done" -> stringResource(R.string.cameras_edit_state_done)
    "failed" -> stringResource(R.string.cameras_edit_state_failed)
    else -> state
}

package dev.nullsect0r.blindspot.ui.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.nav.LocationSource
import dev.nullsect0r.blindspot.packs.PackWorker
import dev.nullsect0r.blindspot.search.ResultKind
import dev.nullsect0r.blindspot.search.SearchResult
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.Routes
import dev.nullsect0r.blindspot.ui.cameras.CameraDetail
import dev.nullsect0r.blindspot.ui.cameras.MarkCameraPanel
import dev.nullsect0r.blindspot.ui.map.BsMap
import dev.nullsect0r.blindspot.ui.map.MapData
import dev.nullsect0r.blindspot.ui.map.MapMove
import dev.nullsect0r.blindspot.ui.map.RouteLine
import dev.nullsect0r.blindspot.ui.theme.*
import dev.nullsect0r.blindspot.util.rememberOnline
import kotlinx.coroutines.flow.collectLatest

@Composable
fun HomeScreen(vm: HomeVm, go: (String) -> Unit, onNavigate: () -> Unit) {
    val g = vm.g
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val settings by g.settings.state.collectAsStateWithLifecycle()
    val packs by g.packs.installed.collectAsStateWithLifecycle()
    val camSet by g.cameras.set.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val sheet by vm.sheet.collectAsStateWithLifecycle()
    val move by vm.move.collectAsStateWithLifecycle()
    val viewport by vm.viewport.collectAsStateWithLifecycle()
    val pin by vm.pin.collectAsStateWithLifecycle()
    val stops by vm.stops.collectAsStateWithLifecycle()
    val planUi by vm.planUi.collectAsStateWithLifecycle()
    val picking by vm.picking.collectAsStateWithLifecycle()
    val selCam by vm.selectedCamera.collectAsStateWithLifecycle()
    val marking by vm.marking.collectAsStateWithLifecycle()
    val fix by g.nav.fix.collectAsStateWithLifecycle()
    val online = rememberOnline()
    var toast by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600

    // Location: asked for when it's needed (recenter, my location), never at launch.
    var hasLoc by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    var locDenied by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        hasLoc = r[Manifest.permission.ACCESS_FINE_LOCATION] == true || r[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        locDenied = !hasLoc
    }
    // A light location watch while the map is open (for "my location" and the puck).
    DisposableEffect(hasLoc) {
        val src = LocationSource(ctx)
        if (hasLoc) {
            src.lastKnown()?.let { if (g.nav.fix.value == null) g.nav.fix.value = it }
            if (g.nav.mode.value != dev.nullsect0r.blindspot.nav.Mode.NAVIGATING && g.nav.mode.value != dev.nullsect0r.blindspot.nav.Mode.FREEDRIVE)
                runCatching { src.start({ if (g.nav.mode.value != dev.nullsect0r.blindspot.nav.Mode.NAVIGATING && g.nav.mode.value != dev.nullsect0r.blindspot.nav.Mode.FREEDRIVE) g.nav.fix.value = it }) }
        }
        onDispose { src.stop() }
    }
    var centeredOnce by remember { mutableStateOf(false) }
    LaunchedEffect(fix, packs) {
        val f = fix ?: return@LaunchedEffect
        if (!centeredOnce && stops.isEmpty()) { centeredOnce = true; vm.move.value = MapMove.To(f.pos, 14.0) }
    }
    LaunchedEffect(packs) {
        if (!centeredOnce && fix == null && packs.isNotEmpty()) { centeredOnce = true; vm.move.value = MapMove.Fit(packs.first().box, bottomDp = 200) }
    }

    LaunchedEffect(Unit) {
        vm.eventFlow.collectLatest { e ->
            when (e) {
                HomeEvent.StartNavigation -> onNavigate()
                is HomeEvent.Toast -> toast = e.text
                HomeEvent.Haptic -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(3500); toast = null } }

    // Map data.
    val ready = planUi as? PlanUi.Ready
    val visibleCams = remember(camSet, settings.hiddenBrands, settings.hiddenOperators, settings.hiddenSources) {
        camSet.cameras.filter { c ->
            (c.brand == null || c.brand !in settings.hiddenBrands) && (c.operator == null || c.operator !in settings.hiddenOperators) &&
                c.sources.any { it.wire !in settings.hiddenSources }
        }
    }
    val chosen = ready?.plan?.option(ready.selected)
    val mapData = MapData(
        style = settings.mapStyle,
        pmtiles = packs.map { g.packs.file(it.region, "basemap.pmtiles") }.filter { it.exists() },
        cameras = visibleCams, zones = settings.zones(), showCameras = settings.showCameras, showCones = settings.showCones,
        showRoute = settings.showRoute,
        routes = ready?.plan?.options?.map { RouteLine(it.kind, it.route.points, it.kind == ready.selected) } ?: emptyList(),
        routeCameraIds = chosen?.hits?.map { it.camera.id }?.toSet() ?: emptySet(),
        stops = stops.mapNotNull { it.pos },
        pin = pin?.pos,
        me = fix,
        outlines = if (packs.isEmpty()) listOfNotNull(viewport?.center?.let { g.packs.regionAt(it)?.box } ?: g.packs.bundledRegions.firstOrNull { it.id == suggestedRegion() }?.box) else emptyList(),
        markPreview = marking,
    )
    val inView = remember(viewport, visibleCams) { viewport?.box?.let { b -> visibleCams.count { b.contains(it.pos) } } ?: 0 }

    Box(Modifier.fillMaxSize().background(Tokens.ink)) {
        BsMap(
            mapData, move, Modifier.fillMaxSize(),
            onTap = { vm.onMapTap(it) },
            onLongPress = { vm.onLongPress(it) },
            onCamera = { vm.selectedCamera.value = it; vm.pin.value = null; vm.sheet.value = Sheet.PEEK },
            onViewport = { vm.viewport.value = it },
        )

        // Picking crosshair.
        if (picking != null || marking != null) {
            Box(Modifier.align(Alignment.Center).size(28.dp)) {
                Box(Modifier.align(Alignment.Center).size(28.dp, 2.dp).background(Tokens.bone))
                Box(Modifier.align(Alignment.Center).size(2.dp, 28.dp).background(Tokens.bone))
            }
        }

        // Top: search, menu, chips.
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp).then(if (wide) Modifier.widthIn(max = 420.dp) else Modifier)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BsTextField(
                    query, vm::onQuery, Modifier.weight(1f).background(Tokens.ink2),
                    placeholder = stringResource0(R.string.search_hint), leading = Icons.Outlined.Search,
                    imeAction = ImeAction.Search, onIme = { results.firstOrNull()?.let(vm::choose) },
                )
                Spacer(Modifier.width(8.dp))
                Box {
                    BsIconButton(Icons.Outlined.Menu, "Menu", { menu = true })
                    DropdownMenu(menu, { menu = false }, Modifier.background(Tokens.ink2).border(1.dp, Tokens.line)) {
                        listOf(
                            Triple("Regions", Icons.Outlined.Download, Routes.REGIONS),
                            Triple("Cameras", Icons.Outlined.Videocam, Routes.CAMERAS),
                            Triple("Trips & exposure", Icons.Outlined.Timeline, Routes.TRIPS),
                            Triple("Learn", Icons.Outlined.MenuBook, Routes.LEARN),
                            Triple("Settings", Icons.Outlined.Settings, Routes.SETTINGS),
                        ).forEach { (t, i, r) ->
                            DropdownMenuItem({ Text(t, style = Type.body, color = Tokens.bone) }, { menu = false; go(r) }, leadingIcon = { Icon(i, null, tint = Tokens.paper) })
                        }
                    }
                }
            }
            AnimatedVisibility(query.isNotBlank(), enter = fadeIn(tween(LocalMotion.current.small)), exit = fadeOut(tween(LocalMotion.current.small))) {
                SearchResults(results, query, packs.isEmpty(), vm::choose)
            }
            if (query.isBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.showCameras && camSet.cameras.isNotEmpty())
                        Chip("$inView in view · ${camSet.cameras.size}", icon = Icons.Outlined.Videocam, color = Tokens.bone, modifier = Modifier.semantics { contentDescription = "$inView cameras in view, ${camSet.cameras.size} in total" })
                    if (!online) Chip(stringResource0(R.string.offline_chip), icon = Icons.Outlined.CloudOff)
                }
                if (g.packs.mixedBuilds()) { Spacer(Modifier.height(8.dp)); Banner("Your regions are from different builds; cross-state routes may fail.", Icons.Outlined.Warning, action = "Update all", onAction = { packs.forEach { PackWorker.start(ctx, it.region) } }) }
                if (locDenied) { Spacer(Modifier.height(8.dp)); Banner("Location is off. Plan by search or by tapping the map.", Icons.Outlined.LocationOff, action = "Settings", onAction = { openAppSettings(ctx) }) }
            }
            if (picking != null) {
                Spacer(Modifier.height(8.dp))
                Banner(
                    "Tap the map to set ${stopLabel(picking!!, stops.size).lowercase()}",
                    Icons.Outlined.AdsClick, tone = Tokens.accentBright,
                    action = "Set here", onAction = { viewport?.center?.let { vm.onMapTap(it) } },
                )
            }
        }

        // Right-hand controls.
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BsIconButton(Icons.Outlined.Add, "Zoom in", { viewport?.let { vm.move.value = MapMove.To(it.center, it.zoom + 1) } })
            BsIconButton(Icons.Outlined.Remove, "Zoom out", { viewport?.let { vm.move.value = MapMove.To(it.center, it.zoom - 1) } })
            if ((viewport?.bearing ?: 0.0) != 0.0) BsIconButton(Icons.Outlined.Explore, "Point north", { viewport?.let { vm.move.value = MapMove.To(it.center, it.zoom) } })
            BsIconButton(Icons.Outlined.MyLocation, "My location", {
                if (!hasLoc) permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                else fix?.let { vm.move.value = MapMove.To(it.pos, 15.5) } ?: run { toast = "Waiting for GPS" }
            })
        }

        // Toast.
        AnimatedVisibility(toast != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp),
            enter = slideInVertically(tween(LocalMotion.current.medium)) { -it } + fadeIn(), exit = fadeOut(tween(LocalMotion.current.medium))) {
            Text(toast ?: "", style = Type.small, color = Tokens.bone, modifier = Modifier.padding(horizontal = 16.dp).background(Tokens.ink2).border(1.dp, Tokens.lineStrong).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite })
        }

        // Minimised while a plan is ready: the chosen option and Start stay on screen.
        val readyPlan = planUi as? PlanUi.Ready
        if (!wide && sheet == Sheet.MIN && readyPlan != null && marking == null && selCam == null) {
            val o = readyPlan.plan.option(readyPlan.selected) ?: readyPlan.plan.chosen
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp)
                    .background(Tokens.ink).border(1.dp, Tokens.accent).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                    .semantics { contentDescription = optionSpeech(o) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Label(optionName(o.kind), color = Tokens.accentBright)
                    Text("${o.cameras} camera" + (if (o.cameras == 1) "" else "s") + " · " + Format.duration(o.route.durationS) + " · " + Format.distance(o.route.distanceM, settings.units),
                        style = Type.num(16.sp0()), color = Tokens.bone)
                }
                BsButton("Start", vm::start, icon = Icons.Outlined.Navigation)
            }
        }

        // Sheet (side panel on tablets and landscape).
        val content: @Composable ColumnScope.() -> Unit = {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                when {
                    marking != null -> MarkCameraPanel(marking!!, camSet.brands, onDirection = { vm.marking.value = marking!!.first to it }, onSave = vm::saveMark, onCancel = { vm.marking.value = null })
                    selCam != null -> CameraDetail(selCam!!, settings.units, fix?.pos, onClose = { vm.selectedCamera.value = null },
                        onNavigateTo = { vm.selectedCamera.value = null; vm.directionsTo(selCam!!.pos, selCam!!.brand ?: "Camera") },
                        onEdit = { go(Routes.osmEdit(selCam!!.id)) })
                    stops.isNotEmpty() -> PlanPanel(vm, settings)
                    pin != null -> PinPanel(pin!!, settings.units, fix?.pos, vm)
                    packs.isEmpty() -> NoPackPanel(g.packs.bundledRegions.firstOrNull { it.id == (viewport?.center?.let { c -> g.packs.regionAt(c)?.id } ?: suggestedRegion()) }) { go(Routes.REGIONS) }
                    else -> HomePanel(vm, go)
                }
            }
        }
        if (wide) {
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp).width(400.dp).fillMaxHeight(0.62f).background(Tokens.ink).border(1.dp, Tokens.line), content = content)
        } else {
            DetentSheet(sheet, { vm.sheet.value = it }, peekHeight = if (stops.isNotEmpty() || selCam != null || pin != null || marking != null) 380.dp else 300.dp, Modifier.fillMaxSize(), content)
        }
    }
}

fun stopLabel(i: Int, n: Int) = when (i) { 0 -> "Start"; n - 1 -> "Destination"; else -> "Stop $i" }

/** Suggested first region: from the device time zone, never from GPS (PLAN §9). */
fun suggestedRegion(): String = when (java.util.TimeZone.getDefault().id) {
    "America/Los_Angeles" -> "oregon"
    "America/Denver", "America/Boise" -> "colorado"
    "America/Phoenix" -> "arizona"
    "America/Chicago" -> "illinois"
    "America/New_York", "America/Detroit" -> "new-york"
    "America/Anchorage" -> "alaska"
    "Pacific/Honolulu" -> "hawaii"
    else -> "oregon"
}

fun openAppSettings(ctx: android.content.Context) = ctx.startActivity(
    android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
)

@Composable
fun stringResource0(id: Int) = androidx.compose.ui.res.stringResource(id)

@Composable
private fun SearchResults(results: List<SearchResult>, query: String, noPack: Boolean, onChoose: (SearchResult) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).background(Tokens.ink2).border(1.dp, Tokens.line).heightIn(max = 420.dp)) {
        if (results.isEmpty()) {
            Text(
                if (noPack) "Download a region to search offline. Coordinates and plus codes work anywhere." else "No matches for “$query”. Try a street, a town, a ZIP or coordinates.",
                style = Type.small, color = Tokens.paper, modifier = Modifier.padding(16.dp),
            )
        } else LazyColumn {
            items(results) { r ->
                ListRow(
                    r.name, subtitle = listOfNotNull(r.detail, r.distanceM?.let { Format.distance(it, dev.nullsect0r.blindspot.data.Units.IMPERIAL) }).joinToString(" · ").ifBlank { null },
                    icon = when (r.kind) {
                        ResultKind.COORDINATE -> Icons.Outlined.GpsFixed
                        ResultKind.ZIP -> Icons.Outlined.Markunread
                        ResultKind.STATE, ResultKind.CITY, ResultKind.PLACE -> Icons.Outlined.LocationCity
                        ResultKind.STREET -> Icons.Outlined.Route
                        ResultKind.ADDRESS -> Icons.Outlined.Home
                        else -> Icons.Outlined.Place
                    },
                    onClick = { onChoose(r) },
                )
                Rule()
            }
        }
    }
}

@Composable
private fun PinPanel(pin: SearchResult, units: dev.nullsect0r.blindspot.data.Units, me: LatLon?, vm: HomeVm) {
    val ctx = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(pin.name, style = Type.h2, color = Tokens.bone)
                Text(listOfNotNull(pin.detail, me?.let { Format.distance(Geo.distance(it, pin.pos), units) + " away" }).joinToString(" · "), style = Type.small, color = Tokens.paper)
                Text(Format.coords(pin.pos.lat, pin.pos.lon), style = Type.num(13.sp0()), color = Tokens.label)
            }
            BsIconButton(Icons.Outlined.Close, "Close", { vm.pin.value = null }, filled = false)
        }
        Spacer(Modifier.height(16.dp))
        BsButton("Directions", { vm.directionsTo(pin.pos, pin.name) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Directions)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton("Save", { vm.savePlace(PlaceKind.FAVOURITE, pin.name, pin.pos, pin.detail) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.BookmarkBorder)
            BsButton("Mark camera", { vm.beginMark(pin.pos) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.AddAPhoto)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton("Home", { vm.savePlace(PlaceKind.HOME, pin.name, pin.pos, pin.detail) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Home)
            BsButton("Work", { vm.savePlace(PlaceKind.WORK, pin.name, pin.pos, pin.detail) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Work)
            BsButton("Share", { dev.nullsect0r.blindspot.ui.share.Share.place(ctx, pin.name, pin.pos) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Share)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun NoPackPanel(region: dev.nullsect0r.blindspot.packs.RegionInfo?, onRegions: () -> Unit) {
    val ctx = LocalContext.current
    val name = region?.name ?: "your state"
    StateView(
        Icons.Outlined.Map, "No map here yet",
        "Blindspot works offline: download $name once and search, planning and navigation all run on your phone. Nothing about where you are is sent anywhere.",
        action = "Download $name" + (region?.size?.let { " · ${PackWorker.mb(it)} MB" } ?: ""),
        onAction = { if (region != null) { PackWorker.start(ctx, region.id); onRegions() } else onRegions() },
        secondary = "Choose another region", onSecondary = onRegions,
    )
}

fun Int.sp0() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)


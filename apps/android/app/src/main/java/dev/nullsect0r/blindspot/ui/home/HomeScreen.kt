package dev.nullsect0r.blindspot.ui.home

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
    val res = androidx.compose.ui.platform.LocalResources.current
    val haptic = LocalHapticFeedback.current
    val settings by g.settings.state.collectAsStateWithLifecycle()
    val packs by g.packs.installed.collectAsStateWithLifecycle()
    val camSet by g.cameras.set.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val recentQueries by vm.recentQueries.collectAsStateWithLifecycle()
    val alongRoute by vm.alongRoute.collectAsStateWithLifecycle()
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
    // First view: your position at street level. Packs usually load before the first fix, so the state's
    // outline shows meanwhile; a fix in the first 10 s still takes over (later, you may be panning).
    var centeredOnce by remember { mutableStateOf(false) }
    var fittedPack by remember { mutableStateOf(false) }
    val shownAt = remember { android.os.SystemClock.elapsedRealtime() }
    LaunchedEffect(fix, packs) {
        val f = fix ?: return@LaunchedEffect
        val early = !fittedPack || android.os.SystemClock.elapsedRealtime() - shownAt < 10_000
        if (!centeredOnce && stops.isEmpty() && early) { centeredOnce = true; vm.move.value = MapMove.To(f.pos, 14.0) }
    }
    LaunchedEffect(packs) {
        if (!centeredOnce && !fittedPack && fix == null && packs.isNotEmpty()) { fittedPack = true; vm.move.value = MapMove.Fit(packs.first().box, bottomDp = 200) }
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
        routes = ready?.plan?.options?.map { RouteLine(it.kind, it.route.points, it.kind == ready.selected) }
            ?: (planUi as? PlanUi.Working)?.draft?.let { listOf(RouteLine(dev.nullsect0r.blindspot.core.avoid.OptionKind.FASTEST, it, true)) } ?: emptyList(),
        routeCameraIds = chosen?.hits?.map { it.camera.id }?.toSet() ?: emptySet(),
        stops = stops.mapNotNull { it.pos },
        pin = pin?.pos,
        results = if (query.isNotBlank()) results.take(20).map { it.pos } else emptyList(),
        me = fix,
        outlines = if (packs.isEmpty()) listOfNotNull(viewport?.center?.let { g.packs.regionAt(it)?.box } ?: g.packs.bundledRegions.firstOrNull { it.id == suggestedRegion() }?.box) else emptyList(),
        markPreview = marking,
        sightings = dev.nullsect0r.blindspot.ghostkit.GhostKitLink.sightings.collectAsStateWithLifecycle().value,
    )
    val inView = remember(viewport, visibleCams) { viewport?.box?.let { b -> visibleCams.count { b.contains(it.pos) } } ?: 0 }

    Box(Modifier.fillMaxSize().background(Tokens.ink)) {
        // TalkBack has no long press on the map: the same action on the map centre, from TalkBack's actions.
        val mapAction = stringResource(if (stops.size >= 2 && stops.all { it.pos != null }) R.string.map_action_via else R.string.map_action_pin)
        BsMap(
            mapData, move,
            Modifier.fillMaxSize(),
            onTap = { vm.onMapTap(it) },
            onLongPress = { vm.onLongPress(it) },
            onCamera = { vm.selectedCamera.value = it; vm.pin.value = null; vm.sheet.value = Sheet.PEEK },
            onViewport = { vm.viewport.value = it },
            longPressActionLabel = mapAction,
        )

        // Picking crosshair.
        if (picking != null || marking != null) {
            Box(Modifier.align(Alignment.Center).size(28.dp)) {
                Box(Modifier.align(Alignment.Center).size(28.dp, 2.dp).background(Tokens.bone))
                Box(Modifier.align(Alignment.Center).size(2.dp, 28.dp).background(Tokens.bone))
            }
        }

        // Search results and the tap-the-map banner sit above the map, under the sheet: make room for them
        // (a full sheet hid them, yet TalkBack still focused them).
        LaunchedEffect(query.isNotBlank(), picking != null) {
            if (!wide && (query.isNotBlank() || picking != null) && vm.sheet.value != Sheet.MIN) vm.sheet.value = Sheet.MIN
        }

        // Top: search, menu, chips.
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp).then(if (wide) Modifier.widthIn(max = 420.dp) else Modifier)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BsTextField(
                    query, vm::onQuery, Modifier.weight(1f).background(Tokens.ink2),
                    placeholder = stringResource0(R.string.search_hint_poi), leading = Icons.Outlined.Search,
                    imeAction = ImeAction.Search, onIme = { results.firstOrNull()?.let(vm::choose) },
                )
                Spacer(Modifier.width(8.dp))
                Box {
                    BsIconButton(Icons.Outlined.Menu, stringResource(R.string.home_menu), { menu = true })
                    DropdownMenu(menu, { menu = false }, Modifier.background(Tokens.ink2).border(1.dp, Tokens.line)) {
                        listOf(
                            Triple(stringResource(R.string.home_menu_regions), Icons.Outlined.Download, Routes.REGIONS),
                            Triple(stringResource(R.string.home_menu_cameras), Icons.Outlined.Videocam, Routes.CAMERAS),
                            Triple(stringResource(R.string.home_menu_trips), Icons.Outlined.Timeline, Routes.TRIPS),
                            Triple(stringResource(R.string.home_menu_learn), Icons.Outlined.MenuBook, Routes.LEARN),
                            Triple(stringResource(R.string.common_settings), Icons.Outlined.Settings, Routes.SETTINGS),
                        ).forEach { (t, i, r) ->
                            DropdownMenuItem({ Text(t, style = Type.body, color = Tokens.bone) }, { menu = false; go(r) }, leadingIcon = { Icon(i, null, tint = Tokens.paper) })
                        }
                    }
                }
            }
            // With a route planned: search beside it (gas on the way) instead of around the map.
            if (ready != null) {
                Spacer(Modifier.height(8.dp))
                Chip(stringResource(R.string.search_along_route), icon = if (alongRoute) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    color = if (alongRoute) Tokens.accentBright else Tokens.paper, onClick = { vm.setAlongRoute(!alongRoute) })
            }
            AnimatedVisibility(query.isNotBlank(), enter = fadeIn(tween(LocalMotion.current.small)), exit = fadeOut(tween(LocalMotion.current.small))) {
                SearchResults(
                    results, query, packs.isEmpty(), searching, alongRoute && ready != null, settings.units,
                    onChoose = vm::choose, onDirections = vm::directionsToResult,
                    onCategory = { vm.searchFor(it.words.first()) }, onNearInstead = { vm.setAlongRoute(false) },
                )
            }
            // Results on the map: frame the first ten so the numbered markers are in view.
            LaunchedEffect(results) {
                val top = results.take(10).map { it.pos }
                if (query.isNotBlank() && top.size >= 2 && results.first().category != null) vm.move.value = MapMove.Fit(dev.nullsect0r.blindspot.core.geo.BBox.of(top), bottomDp = 120)
            }
            if (query.isBlank()) {
                Spacer(Modifier.height(8.dp))
                CategoryChips({ vm.searchFor(it.words.first()) })
                if (recentQueries.isNotEmpty()) { Spacer(Modifier.height(8.dp)); RecentQueries(recentQueries, vm::searchFor, vm::clearRecentQueries) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.showCameras && camSet.cameras.isNotEmpty()) {
                        val chipCd = pluralStringResource(R.plurals.home_in_view_cd, inView, inView, camSet.cameras.size)
                        Chip(stringResource(R.string.home_in_view, inView, camSet.cameras.size), icon = Icons.Outlined.Videocam, color = Tokens.bone, modifier = Modifier.semantics { contentDescription = chipCd })
                    }
                    if (!online) Chip(stringResource0(R.string.offline_chip), icon = Icons.Outlined.CloudOff)
                }
                if (g.packs.mixedBuilds()) { Spacer(Modifier.height(8.dp)); Banner(stringResource(R.string.home_mixed_builds), Icons.Outlined.Warning, action = stringResource(R.string.home_update_all), onAction = { packs.forEach { PackWorker.start(ctx, it.region) } }) }
                if (locDenied) { Spacer(Modifier.height(8.dp)); Banner(stringResource(R.string.home_location_off), Icons.Outlined.LocationOff, action = stringResource(R.string.common_settings), onAction = { openAppSettings(ctx) }) }
            }
            if (picking != null) {
                Spacer(Modifier.height(8.dp))
                Banner(
                    stringResource(R.string.home_tap_to_set, stopLabel(ctx, picking!!, stops.size).lowercase(java.util.Locale.getDefault())),
                    Icons.Outlined.AdsClick, tone = Tokens.accentBright,
                    action = stringResource(R.string.home_set_here), onAction = { viewport?.center?.let { vm.onMapTap(it) } },
                )
            }
        }

        // Right-hand controls (not while the full sheet covers them: TalkBack would focus hidden buttons).
        if (wide || sheet != Sheet.FULL) Column(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BsIconButton(Icons.Outlined.Add, stringResource(R.string.home_zoom_in), { viewport?.let { vm.move.value = MapMove.To(it.center, it.zoom + 1) } })
            BsIconButton(Icons.Outlined.Remove, stringResource(R.string.home_zoom_out), { viewport?.let { vm.move.value = MapMove.To(it.center, it.zoom - 1) } })
            if ((viewport?.bearing ?: 0.0) != 0.0) BsIconButton(Icons.Outlined.Explore, stringResource(R.string.home_point_north), { viewport?.let { vm.move.value = MapMove.To(it.center, it.zoom) } })
            val waitingGps = stringResource(R.string.home_waiting_gps)
            BsIconButton(Icons.Outlined.MyLocation, stringResource(R.string.home_my_location), {
                if (!hasLoc) permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                else fix?.let { vm.move.value = MapMove.To(it.pos, 15.5) } ?: run { toast = waitingGps }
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
            val speech = optionSpeech(ctx, o)
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp)
                    .background(Tokens.ink).border(1.dp, Tokens.accent).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                    .semantics { contentDescription = speech },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Label(optionName(ctx, o.kind), color = Tokens.accentBright)
                    Text(pluralStringResource(R.plurals.plan_cameras_count, o.cameras, o.cameras) + " · " + Format.duration(o.route.durationS) + " · " + Format.distance(o.route.distanceM, settings.units),
                        style = Type.num(16.sp0()), color = Tokens.bone)
                }
                BsButton(stringResource(R.string.plan_start), vm::start, icon = Icons.Outlined.Navigation)
            }
        }

        // Sheet (side panel on tablets and landscape).
        val content: @Composable ColumnScope.() -> Unit = {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                when {
                    marking != null -> MarkCameraPanel(marking!!, camSet.brands, onDirection = { vm.marking.value = marking!!.first to it }, onSave = vm::saveMark, onCancel = { vm.marking.value = null })
                    selCam != null -> CameraDetail(selCam!!, settings.units, fix?.pos, onClose = { vm.selectedCamera.value = null },
                        onNavigateTo = { vm.selectedCamera.value = null; vm.directionsTo(selCam!!.pos, selCam!!.brand ?: res.getString(R.string.home_camera)) },
                        onEdit = { go(Routes.osmEdit(selCam!!.id)) })
                    stops.isNotEmpty() -> PlanPanel(vm, settings)
                    pin != null -> PinPanel(pin!!, settings.units, fix?.pos, vm)
                    packs.isEmpty() -> {
                        // The server's index (one file for everyone, so it says nothing about where you are) has each
                        // state's size, for "Download Oregon · 1.3 GB".
                        var sizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
                        LaunchedEffect(settings.packServer) {
                            sizes = withContext(Dispatchers.IO) {
                                runCatching {
                                    g.packs.json.decodeFromString<dev.nullsect0r.blindspot.packs.RegionList>(g.http.get(settings.packServer.trimEnd('/') + "/index.json").decodeToString())
                                        .regions.mapNotNull { r -> r.size?.let { r.id to it } }.toMap()
                                }.getOrDefault(emptyMap())
                            }
                        }
                        val region = g.packs.bundledRegions.firstOrNull { it.id == (viewport?.center?.let { c -> g.packs.regionAt(c)?.id } ?: suggestedRegion()) }
                        NoPackPanel(region?.let { r -> sizes[r.id]?.let { r.copy(size = it) } ?: r }) { go(Routes.REGIONS) }
                    }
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

fun stopLabel(ctx: android.content.Context, i: Int, n: Int) = when (i) { 0 -> ctx.getString(R.string.plan_stop_start); n - 1 -> ctx.getString(R.string.plan_stop_destination); else -> ctx.getString(R.string.plan_stop_n, i) }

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
private fun PinPanel(pin: SearchResult, units: dev.nullsect0r.blindspot.data.Units, me: LatLon?, vm: HomeVm) {
    val ctx = LocalContext.current
    // Save asks for a name ("School", "Gym"); the address stays as the detail. The car lists places by this name.
    var naming by remember { mutableStateOf(false) }
    if (naming) PlaceNameDialog(pin.name, onDismiss = { naming = false }) { name ->
        naming = false
        val custom = name.isNotBlank() && name != pin.name
        vm.savePlace(PlaceKind.FAVOURITE, name.ifBlank { pin.name }, pin.pos, if (custom) pin.name else pin.detail)
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(pin.name, style = Type.h2, color = Tokens.bone)
                Text(listOfNotNull(pin.detail, me?.let { stringResource(R.string.pin_away, Format.distance(Geo.distance(it, pin.pos), units)) }).joinToString(" · "), style = Type.small, color = Tokens.paper)
                Text(Format.coords(pin.pos.lat, pin.pos.lon), style = Type.num(13.sp0()), color = Tokens.label)
            }
            BsIconButton(Icons.Outlined.Close, stringResource(R.string.common_close), { vm.pin.value = null }, filled = false)
        }
        Spacer(Modifier.height(16.dp))
        BsButton(stringResource(R.string.pin_directions), { vm.directionsTo(pin.pos, pin.name) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Directions)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton(stringResource(R.string.common_save), { naming = true }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.BookmarkBorder)
            BsButton(stringResource(R.string.pin_mark_camera), { vm.beginMark(pin.pos) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.AddAPhoto)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton(stringResource(R.string.home_place_home), { vm.savePlace(PlaceKind.HOME, pin.name, pin.pos, pin.detail) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Home)
            BsButton(stringResource(R.string.home_place_work), { vm.savePlace(PlaceKind.WORK, pin.name, pin.pos, pin.detail) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Work)
            BsButton(stringResource(R.string.common_share), { dev.nullsect0r.blindspot.ui.share.Share.place(ctx, pin.name, pin.pos) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Share)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun NoPackPanel(region: dev.nullsect0r.blindspot.packs.RegionInfo?, onRegions: () -> Unit) {
    val ctx = LocalContext.current
    val name = region?.name ?: stringResource(R.string.nopack_your_state)
    StateView(
        Icons.Outlined.Map, stringResource(R.string.nopack_title),
        stringResource(R.string.nopack_body, name),
        action = region?.size?.let { stringResource(R.string.nopack_download_size, name, PackWorker.mb(it)) } ?: stringResource(R.string.nopack_download, name),
        onAction = { if (region != null) { PackWorker.start(ctx, region.id); onRegions() } else onRegions() },
        secondary = stringResource(R.string.nopack_choose_another), onSecondary = onRegions,
    )
}

fun Int.sp0() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)


/** Name a saved place: prefilled with the address, so Save then Save keeps today's behaviour. */
@Composable
private fun PlaceNameDialog(default: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(default) }
    androidx.compose.ui.window.Dialog(onDismiss) {
        Column(Modifier.background(Tokens.ink2).border(1.dp, Tokens.line).padding(20.dp)) {
            Text(stringResource(R.string.place_name_title), style = Type.h3, color = Tokens.bone)
            Spacer(Modifier.height(12.dp))
            dev.nullsect0r.blindspot.ui.theme.BsTextField(name, { name = it }, label = stringResource(R.string.place_name_label), placeholder = stringResource(R.string.place_name_hint))
            Spacer(Modifier.height(16.dp))
            BsButton(stringResource(R.string.common_save), { onSave(name.trim()) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            BsButton(stringResource(R.string.common_cancel), onDismiss, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
        }
    }
}

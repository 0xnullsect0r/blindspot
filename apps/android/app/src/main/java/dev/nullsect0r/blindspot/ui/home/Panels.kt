package dev.nullsect0r.blindspot.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.nullsect0r.blindspot.core.avoid.Exposure
import dev.nullsect0r.blindspot.core.avoid.NoRouteReason
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.PlanStage
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.avoid.UnavoidableReason
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.data.AppSettings
import dev.nullsect0r.blindspot.data.Place
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.nav.NavService
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.Routes
import dev.nullsect0r.blindspot.ui.share.Share
import dev.nullsect0r.blindspot.ui.share.GpxDialog
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.launch

fun optionName(k: OptionKind) = when (k) { OptionKind.FASTEST -> "Fastest"; OptionKind.FEWEST -> "Fewest cameras"; OptionKind.BALANCED -> "Balanced" }

fun stageText(s: PlanStage) = when (s) {
    PlanStage.FindingFastest -> "Finding fastest"
    is PlanStage.Avoiding -> "Avoiding ${s.cameras} camera" + if (s.cameras == 1) "" else "s"
    is PlanStage.Nudging -> "Trying a way round (${s.attempt} of 15)"
    PlanStage.CheckingDetour -> "Checking detour"
    is PlanStage.Leg -> "Leg ${s.index + 1} of ${s.of}"
}

/** Spoken summary for TalkBack: "Fewest cameras, 0 cameras, 24 minutes, 6 minutes longer". */
fun optionSpeech(o: RouteOption): String {
    val min = Math.round(o.route.durationS / 60)
    val extra = Math.round(o.extraS / 60)
    return "${optionName(o.kind)}, ${o.cameras} camera${if (o.cameras == 1) "" else "s"}, $min minutes" +
        (if (extra > 0) ", $extra minutes longer" else "") + ", exposure ${o.exposure.label}"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlanPanel(vm: HomeVm, s: AppSettings) {
    val ctx = LocalContext.current
    val stops by vm.stops.collectAsStateWithLifecycle()
    val ui by vm.planUi.collectAsStateWithLifecycle()
    val canUndo by vm.canUndo.collectAsStateWithLifecycle()
    var showOptions by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Plan", style = Type.h2, color = Tokens.bone, modifier = Modifier.weight(1f))
            if (canUndo) BsIconButton(Icons.AutoMirrored.Outlined.Undo, "Undo", vm::undo, filled = false)
            BsIconButton(Icons.Outlined.Tune, "Route options", { showOptions = !showOptions }, filled = false, active = showOptions)
            BsIconButton(Icons.Outlined.Close, "Start over", vm::cancelPlanning, filled = false)
        }
        // Stops.
        Row {
            Column(Modifier.weight(1f)) {
                stops.forEachIndexed { i, st ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).border(1.dp, Tokens.line)
                            .combinedClickable(onClick = { vm.picking.value = i }, onLongClick = { if (stops.size > 2 && i in 1 until stops.lastIndex) vm.removeStop(i) })
                            .padding(horizontal = 12.dp)
                            .semantics { contentDescription = "${stopLabel(i, stops.size)}: ${st.name.ifBlank { "not set" }}. Tap to change." },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(when (i) { 0 -> "From"; stops.lastIndex -> "To"; else -> "Via $i" }, Modifier.width(56.dp))
                        Text(st.name.ifBlank { if (i == 0) "Choose start" else "Choose destination" }, style = Type.body, color = if (st.pos == null) Tokens.label else Tokens.bone, maxLines = 1, modifier = Modifier.weight(1f))
                        if (i == 0 && st.name != "My location") BsIconButton(Icons.Outlined.MyLocation, "Use my location", { vm.useMyLocation(0) }, filled = false, tint = Tokens.paper)
                        if (i in 1 until stops.lastIndex) BsIconButton(Icons.Outlined.Close, "Remove stop $i", { vm.removeStop(i) }, filled = false, tint = Tokens.paper)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            BsIconButton(Icons.Outlined.SwapVert, "Swap start and destination", vm::swap)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton("Add stop", { vm.addVia() }, kind = ButtonKind.GHOST, icon = Icons.Outlined.AddLocationAlt)
            if (stops.size > 3) BsButton("Optimise order", vm::optimiseOrder, kind = ButtonKind.GHOST, icon = Icons.Outlined.Sort)
            if (stops.size > 2) BsButton("Clear all", vm::clearVias, kind = ButtonKind.GHOST)
        }
        Text("Long-press the map to add a stop there; long-press a stop to remove it.", style = Type.small, color = Tokens.label)

        AnimatedVisibility(showOptions) { RouteOptions(vm, s) }

        Spacer(Modifier.height(12.dp))
        when (val u = ui) {
            PlanUi.Idle -> Text("Choose where you're going.", style = Type.body, color = Tokens.paper)
            is PlanUi.Working -> Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Tokens.accent)); Spacer(Modifier.width(10.dp))
                Text(stageText(u.stage), style = Type.num(15.sp), color = Tokens.bone)
            }
            is PlanUi.Failed -> NoRouteView(u, vm, s)
            is PlanUi.Ready -> {
                val plan = u.plan
                val sel = plan.option(u.selected) ?: plan.chosen
                val fastest = plan.option(OptionKind.FASTEST)!!
                // Headline.
                Text(
                    if (sel.cameras == 0) "No cameras will scan your plates" else "${sel.cameras} camera${if (sel.cameras == 1) "" else "s"} will scan your plates",
                    style = Type.h3, color = Tokens.bone, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (fastest.cameras > 0 && sel.cameras < fastest.cameras) {
                    val pct = Math.round(100.0 * (fastest.cameras - sel.cameras) / fastest.cameras)
                    Text("$pct% fewer cameras than the fastest route", style = Type.small, color = Tokens.accentBright)
                }
                plan.fewestOverBudgetS?.let { over ->
                    if (u.selected != OptionKind.FEWEST && plan.option(OptionKind.FEWEST) != null) {
                        Spacer(Modifier.height(8.dp))
                        Banner("Fewest cameras adds ${Format.duration(over)}; showing ${optionName(u.selected)}.", Icons.Outlined.Timer, action = "Show it", onAction = { vm.select(OptionKind.FEWEST) })
                    }
                }
                Spacer(Modifier.height(12.dp))
                plan.options.forEach { o -> OptionCard(o, o.kind == u.selected, s.units) { vm.select(o.kind) }; Spacer(Modifier.height(8.dp)) }
                Spacer(Modifier.height(4.dp))
                BsButton("Start", vm::start, Modifier.fillMaxWidth(), icon = Icons.Outlined.Navigation)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BsButton("GPX", { exportOpen = true }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.FileDownload)
                    BsButton("Share", { Share.route(ctx, stops, u.selected, s) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.Share)
                    BsButton("QR", { Share.showQr.value = Share.routeLink(stops, u.selected, s) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.QrCode2)
                }
                if (exportOpen) GpxDialog(stops.lastOrNull()?.name ?: "route", onDismiss = { exportOpen = false }) { name, openIn ->
                    exportOpen = false
                    Share.gpx(ctx, name, sel, stops, openIn)
                }
                // Cameras on the route, and unavoidable ones by street.
                if (sel.hits.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    LabelRule("Cameras on this route")
                    val unav = plan.unavoidable.associateBy { it.camera.id }
                    sel.hits.forEach { h ->
                        val why = unav[h.camera.id]?.reason
                        ListRow(
                            (h.camera.brand ?: "Camera") + (sel.route.streetAt(h.segmentIndex)?.let { " · $it" } ?: ""),
                            subtitle = Format.distance(h.alongM, s.units) + " in" + when (why) {
                                UnavoidableReason.AT_START -> " · unavoidable: at your start"
                                UnavoidableReason.AT_DESTINATION -> " · unavoidable: at your destination"
                                UnavoidableReason.NO_WAY_AROUND -> " · unavoidable: no way around"
                                else -> if (u.selected != OptionKind.FEWEST) " · avoidable with Fewest cameras" else ""
                            },
                            icon = Icons.Outlined.Videocam, iconTint = Tokens.danger,
                            onClick = { vm.selectedCamera.value = h.camera; vm.move.value = dev.nullsect0r.blindspot.ui.map.MapMove.To(h.camera.pos, 16.0) },
                        )
                        Rule()
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Planned on this phone in ${"%.1f".format(plan.elapsedMs / 1000.0)} s. Nothing was sent anywhere.", style = Type.small, color = Tokens.label)
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun OptionCard(o: RouteOption, selected: Boolean, units: Units, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(if (selected) Tokens.ink3 else Tokens.ink2)
            .border(if (selected) 2.dp else 1.dp, if (selected) Tokens.accent else Tokens.line)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = optionSpeech(o); stateDescription = if (selected) "Selected" else "Not selected" }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).border(1.5.dp, if (selected) Tokens.accentBright else Tokens.paper).padding(3.dp)) { if (selected) Box(Modifier.fillMaxSize().background(Tokens.accentBright)) }
            Spacer(Modifier.width(10.dp))
            Text(optionName(o.kind).uppercase(), style = Type.label, color = if (selected) Tokens.accentBright else Tokens.paper, modifier = Modifier.weight(1f))
            Text(if (!o.withinBudget) "OVER BUDGET" else "", style = Type.label, color = Tokens.dataSlow)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Readout("Cameras", o.cameras.toString(), valueColor = if (o.cameras == 0) Tokens.bone else Tokens.danger)
            Readout("Time", Format.duration(o.route.durationS))
            Readout("Distance", Format.distance(o.route.distanceM, units))
            if (o.kind != OptionKind.FASTEST) Readout("Extra", if (o.extraS > 30) "+" + Format.pct(o.extraPct) else "—")
        }
        Spacer(Modifier.height(6.dp))
        Text("Exposure ${o.exposure.label.uppercase()} · score ${o.proximityPenalty.toInt()}", style = Type.label, color = when (o.exposure) {
            Exposure.LOW -> Tokens.paper; Exposure.MEDIUM -> Tokens.paper; Exposure.HIGH -> Tokens.danger; Exposure.EXTREME -> Tokens.danger
        })
    }
}

@Composable
private fun RouteOptions(vm: HomeVm, s: AppSettings) {
    val scope = vm.viewModelScope
    var ft by remember(s.rangeFt) { mutableFloatStateOf(s.rangeFt.toFloat()) }
    Column(Modifier.padding(top = 12.dp).border(1.dp, Tokens.line).padding(12.dp)) {
        Row { Label("Camera distance", Modifier.weight(1f)); Text(Format.feet(ft.toInt(), s.units), style = Type.num(14.sp), color = Tokens.bone) }
        BsSlider(ft, { ft = (Math.round(it / 10f) * 10).toFloat() }, ZoneSettings.RANGE_FT.first.toFloat()..ZoneSettings.RANGE_FT.last.toFloat(), steps = 46, label = "Camera distance",
            onDone = { scope.launch { vm.g.settings.update { it.copy(rangeFt = ft.toInt()) }; vm.replan() } })
        ToggleRow("Directional zones", s.directional, { v -> scope.launch { vm.g.settings.update { it.copy(directional = v) }; vm.replan() } },
            subtitle = if (s.directional) "A camera covers the way it faces" else "Every camera is a full circle")
        Label("Detour budget")
        Spacer(Modifier.height(6.dp))
        Segmented(listOf(15 to "+15%", 30 to "+30%", 60 to "+60%", -1 to "No limit"), s.budgetPct ?: -1, { v ->
            scope.launch { vm.g.settings.update { it.copy(budgetPct = v.takeIf { it > 0 }, budgetMin = if (v > 0) it.budgetMin ?: 20 else null) }; vm.replan() }
        })
        Spacer(Modifier.height(4.dp))
        Text(if (s.budgetPct == null) "Fewest cameras, however long it takes." else "At most +${s.budgetPct}% and +${s.budgetMin ?: 20} min over the fastest route.", style = Type.small, color = Tokens.label)
        ToggleRow("Avoid service roads and tracks", s.avoidMinorRoads, { v -> scope.launch { vm.g.settings.update { it.copy(avoidMinorRoads = v) }; vm.replan() } })
    }
}

@Composable
private fun NoRouteView(u: PlanUi.Failed, vm: HomeVm, s: AppSettings) {
    val scope = vm.viewModelScope
    when (u.reason) {
        NoRouteReason.MISSING_PACK -> Banner(u.message, Icons.Outlined.Map, tone = Tokens.dataSlow)
        else -> Column {
            Banner(u.message, Icons.Outlined.WrongLocation, tone = Tokens.danger)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BsButton("Try again", { vm.replan(0) }, kind = ButtonKind.SECONDARY)
                if (s.budgetPct != null) BsButton("No detour limit", { scope.launch { vm.g.settings.update { it.copy(budgetPct = null, budgetMin = null) }; vm.replan(0) } }, kind = ButtonKind.GHOST)
            }
        }
    }
}

@Composable
fun HomePanel(vm: HomeVm, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val saved by vm.g.db.places().saved().collectAsStateWithLifecycle(emptyList())
    val recents by vm.g.db.places().recents().collectAsStateWithLifecycle(emptyList())
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton("Plan a route", vm::startPlanning, Modifier.weight(1f), icon = Icons.Outlined.Directions)
            BsButton("Free drive", { NavService.send(ctx, NavService.ACTION_FREE_DRIVE); go(Routes.NAVIGATE) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.DirectionsCar)
        }
        Spacer(Modifier.height(12.dp))
        val home = saved.firstOrNull { it.kind == PlaceKind.HOME }
        val work = saved.firstOrNull { it.kind == PlaceKind.WORK }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlaceTile("Home", home, Icons.Outlined.Home, Modifier.weight(1f)) { p -> vm.directionsTo(p.pos(), "Home") }
            PlaceTile("Work", work, Icons.Outlined.Work, Modifier.weight(1f)) { p -> vm.directionsTo(p.pos(), "Work") }
        }
        val favs = saved.filter { it.kind == PlaceKind.FAVOURITE }
        if (favs.isNotEmpty()) {
            LabelRule("Saved")
            favs.forEach { p -> PlaceRow(p, Icons.Outlined.Bookmark, vm) }
        }
        LabelRule("Recent")
        if (recents.isEmpty()) Text("Places you search for appear here. They stay on this phone.", style = Type.small, color = Tokens.label, modifier = Modifier.padding(vertical = 8.dp))
        recents.take(8).forEach { p -> PlaceRow(p, Icons.Outlined.History, vm) }
        Spacer(Modifier.height(16.dp))
    }
}

private fun Place.pos() = dev.nullsect0r.blindspot.core.geo.LatLon(lat, lon)

@Composable
private fun PlaceTile(label: String, p: Place?, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onGo: (Place) -> Unit) {
    Column(
        modifier.border(1.dp, Tokens.line).clickable(enabled = p != null) { p?.let(onGo) }.padding(12.dp).heightIn(min = 56.dp)
            .semantics { contentDescription = if (p != null) "$label: ${p.name}. Directions." else "$label not set. Drop a pin and choose $label to set it." },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(18.dp), tint = Tokens.paper); Spacer(Modifier.width(8.dp)); Label(label) }
        Text(p?.name ?: "Not set", style = Type.small, color = if (p != null) Tokens.bone else Tokens.label, maxLines = 1)
    }
}

@Composable
private fun PlaceRow(p: Place, icon: androidx.compose.ui.graphics.vector.ImageVector, vm: HomeVm) {
    ListRow(p.name, subtitle = p.detail, icon = icon, onClick = { vm.directionsTo(p.pos(), p.name) }) {
        BsIconButton(Icons.Outlined.Close, "Remove ${p.name}", { vm.viewModelScope.launch { vm.g.db.places().delete(p.id) } }, filled = false, tint = Tokens.label)
    }
    Rule()
}

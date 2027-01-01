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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import android.content.Context
import dev.nullsect0r.blindspot.R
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

fun optionName(ctx: Context, k: OptionKind) = ctx.getString(when (k) { OptionKind.FASTEST -> R.string.plan_option_fastest; OptionKind.FEWEST -> R.string.plan_option_fewest; OptionKind.BALANCED -> R.string.plan_option_balanced })

fun exposureName(ctx: Context, e: Exposure) = ctx.getString(when (e) {
    Exposure.LOW -> R.string.plan_exposure_low; Exposure.MEDIUM -> R.string.plan_exposure_medium
    Exposure.HIGH -> R.string.plan_exposure_high; Exposure.EXTREME -> R.string.plan_exposure_extreme
})

fun stageText(ctx: Context, s: PlanStage) = when (s) {
    PlanStage.FindingFastest -> ctx.getString(R.string.plan_stage_finding_fastest)
    is PlanStage.Avoiding -> ctx.resources.getQuantityString(R.plurals.plan_stage_avoiding, s.cameras, s.cameras)
    is PlanStage.Nudging -> ctx.getString(R.string.plan_stage_nudging, s.attempt, s.of)
    PlanStage.CheckingDetour -> ctx.getString(R.string.plan_stage_checking_detour)
    is PlanStage.Leg -> ctx.getString(R.string.plan_stage_leg, s.index + 1, s.of)
    is PlanStage.Draft -> ctx.getString(R.string.plan_stage_avoiding_start)
    PlanStage.Finishing -> ctx.getString(R.string.plan_stage_finishing)
}

/** "2 hours 45 minutes" rather than "165 minutes"; minutes alone under an hour. */
fun spokenDuration(ctx: Context, totalMin: Int): String {
    val r = ctx.resources
    val h = totalMin / 60; val m = totalMin % 60
    val mins = r.getQuantityString(R.plurals.plan_speech_minutes, m, m)
    if (h == 0) return mins
    val hours = r.getQuantityString(R.plurals.plan_speech_hours, h, h)
    return if (m == 0) hours else "$hours $mins"
}

/** Spoken summary for TalkBack: "Fewest cameras, 0 cameras, 24 minutes, 6 minutes longer". */
fun optionSpeech(ctx: Context, o: RouteOption): String {
    val r = ctx.resources
    val min = Math.round(o.route.durationS / 60).toInt()
    // From the rounded times, so "5 minutes" is never followed by "1 minute longer" than another 5.
    val extra = min - Math.round((o.route.durationS - o.extraS) / 60).toInt()
    return "${optionName(ctx, o.kind)}, ${r.getQuantityString(R.plurals.plan_cameras_count, o.cameras, o.cameras)}, ${spokenDuration(ctx, min)}" +
        (if (extra > 0) ", " + r.getQuantityString(R.plurals.plan_speech_longer, extra, extra) else "") + ", " + ctx.getString(R.string.plan_speech_exposure, exposureName(ctx, o.exposure))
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
            Text(stringResource(R.string.plan_title), style = Type.h2, color = Tokens.bone, modifier = Modifier.weight(1f))
            if (canUndo) BsIconButton(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.common_undo), vm::undo, filled = false)
            BsIconButton(Icons.Outlined.Tune, stringResource(R.string.plan_route_options), { showOptions = !showOptions }, filled = false, active = showOptions)
            BsIconButton(Icons.Outlined.Close, stringResource(R.string.plan_start_over), vm::cancelPlanning, filled = false)
        }
        // Stops.
        val myLocation = stringResource(R.string.home_my_location)
        Row {
            Column(Modifier.weight(1f)) {
                stops.forEachIndexed { i, st ->
                    val stopCd = stringResource(R.string.plan_stop_cd, stopLabel(ctx, i, stops.size), st.name.ifBlank { stringResource(R.string.plan_stop_not_set) })
                    val removable = stops.size > 2 && i in 1 until stops.lastIndex
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).border(1.dp, Tokens.line)
                            .combinedClickable(
                                onClickLabel = stringResource(R.string.plan_stop_change), onClick = { vm.picking.value = i },
                                onLongClickLabel = if (removable) stringResource(R.string.plan_remove_stop, i) else null,
                                onLongClick = if (removable) ({ vm.removeStop(i) }) else null,
                            )
                            .padding(horizontal = 12.dp)
                            .semantics { contentDescription = stopCd },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(when (i) { 0 -> stringResource(R.string.plan_label_from); stops.lastIndex -> stringResource(R.string.plan_label_to); else -> stringResource(R.string.plan_label_via, i) }, Modifier.widthIn(min = 56.dp).padding(end = 8.dp))  // natural width at large font sizes: FROM never wraps
                        Text(st.name.ifBlank { st.pos?.let { Format.coords(it.lat, it.lon) } ?: if (i == 0) stringResource(R.string.plan_choose_start) else stringResource(R.string.plan_choose_destination) }, style = Type.body, color = if (st.pos == null) Tokens.label else Tokens.bone, maxLines = 1, modifier = Modifier.weight(1f))
                        if (i == 0 && st.name != myLocation) BsIconButton(Icons.Outlined.MyLocation, stringResource(R.string.plan_use_my_location), { vm.useMyLocation(0) }, filled = false, tint = Tokens.paper)
                        if (i in 1 until stops.lastIndex) BsIconButton(Icons.Outlined.Close, stringResource(R.string.plan_remove_stop, i), { vm.removeStop(i) }, filled = false, tint = Tokens.paper)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            BsIconButton(Icons.Outlined.SwapVert, stringResource(R.string.plan_swap), vm::swap)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton(stringResource(R.string.plan_add_stop), { vm.addVia() }, kind = ButtonKind.GHOST, icon = Icons.Outlined.AddLocationAlt)
            if (stops.size > 3) BsButton(stringResource(R.string.plan_optimise_order), vm::optimiseOrder, kind = ButtonKind.GHOST, icon = Icons.Outlined.Sort)
            if (stops.size > 2) BsButton(stringResource(R.string.plan_clear_all), vm::clearVias, kind = ButtonKind.GHOST)
        }
        Text(stringResource(R.string.plan_long_press_hint), style = Type.small, color = Tokens.label)

        AnimatedVisibility(showOptions) { RouteOptions(vm, s) }

        Spacer(Modifier.height(12.dp))
        when (val u = ui) {
            PlanUi.Idle -> Text(stringResource(R.string.plan_idle), style = Type.body, color = Tokens.paper)
            is PlanUi.Working -> Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Tokens.accent)); Spacer(Modifier.width(10.dp))
                Text(stageText(ctx, u.stage), style = Type.num(15.sp), color = Tokens.bone, modifier = Modifier.weight(1f))
                // A long plan can take a while: stop it and keep the stops to edit.
                BsButton(stringResource(R.string.common_cancel), vm::stopPlanning, kind = ButtonKind.GHOST)
            }
            is PlanUi.Failed -> NoRouteView(u, vm, s)
            is PlanUi.Ready -> {
                val plan = u.plan
                val sel = plan.option(u.selected) ?: plan.chosen
                val fastest = plan.option(OptionKind.FASTEST)!!
                // Headline.
                Text(
                    if (sel.cameras == 0) stringResource(R.string.plan_headline_none) else pluralStringResource(R.plurals.plan_headline_cameras, sel.cameras, sel.cameras),
                    style = Type.h3, color = Tokens.bone, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (fastest.cameras > 0 && sel.cameras < fastest.cameras) {
                    val text = if (sel.cameras == 0) pluralStringResource(R.plurals.plan_avoids_all, fastest.cameras, fastest.cameras)
                    else stringResource(R.string.plan_fewer_pct, Math.round(100.0 * (fastest.cameras - sel.cameras) / fastest.cameras).toInt())
                    Text(text, style = Type.small, color = Tokens.accentBright)
                }
                plan.fewestOverBudgetS?.let { over ->
                    if (u.selected != OptionKind.FEWEST && plan.option(OptionKind.FEWEST) != null) {
                        Spacer(Modifier.height(8.dp))
                        Banner(stringResource(R.string.plan_fewest_adds, Format.duration(over), optionName(ctx, u.selected)), Icons.Outlined.Timer, action = stringResource(R.string.plan_show_it), onAction = { vm.select(OptionKind.FEWEST) })
                    }
                }
                Spacer(Modifier.height(12.dp))
                plan.options.forEach { o -> OptionCard(o, o.kind == u.selected, s.units) { vm.select(o.kind) }; Spacer(Modifier.height(8.dp)) }
                Spacer(Modifier.height(4.dp))
                BsButton(stringResource(R.string.plan_start), vm::start, Modifier.fillMaxWidth(), icon = Icons.Outlined.Navigation)
                Spacer(Modifier.height(8.dp))
                // Three across; stacked when large text would cut "SHARE" to "SHA…".
                val stack = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                val shareButtons: @Composable (Modifier) -> Unit = { m ->
                    BsButton("GPX", { exportOpen = true }, m, kind = ButtonKind.SECONDARY, icon = Icons.Outlined.FileDownload, dense = true)
                    BsButton(stringResource(R.string.common_share), { Share.route(ctx, stops, u.selected, s) }, m, kind = ButtonKind.SECONDARY, icon = Icons.Outlined.Share, dense = true)
                    BsButton("QR", { Share.showQr.value = Share.routeLink(ctx, stops, u.selected, s) }, m, kind = ButtonKind.SECONDARY, icon = Icons.Outlined.QrCode2, dense = true)
                }
                if (stack) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { shareButtons(Modifier.fillMaxWidth()) }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { shareButtons(Modifier.weight(1f)) }
                if (exportOpen) GpxDialog(stops.lastOrNull()?.name ?: "route", onDismiss = { exportOpen = false }) { name, openIn ->
                    exportOpen = false
                    Share.gpx(ctx, name, sel, stops, openIn)
                }
                // Cameras on the route, and unavoidable ones by street.
                if (sel.hits.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    LabelRule(stringResource(R.string.plan_cameras_on_route))
                    val unav = plan.unavoidable.associateBy { it.camera.id }
                    sel.hits.forEach { h ->
                        val why = unav[h.camera.id]?.reason
                        ListRow(
                            (h.camera.brand ?: stringResource(R.string.home_camera)) + (sel.route.streetAt(h.segmentIndex)?.let { " · $it" } ?: ""),
                            subtitle = stringResource(R.string.plan_hit_in, Format.distance(h.alongM, s.units)) + when (why) {
                                UnavoidableReason.AT_START -> " · " + stringResource(R.string.plan_unavoidable_at_start)
                                UnavoidableReason.AT_DESTINATION -> " · " + stringResource(R.string.plan_unavoidable_at_destination)
                                UnavoidableReason.NO_WAY_AROUND -> " · " + stringResource(R.string.plan_unavoidable_no_way_around)
                                else -> if (u.selected != OptionKind.FEWEST) " · " + stringResource(R.string.plan_avoidable_with_fewest) else ""
                            },
                            icon = Icons.Outlined.Videocam, iconTint = Tokens.danger,
                            onClick = { vm.selectedCamera.value = h.camera; vm.move.value = dev.nullsect0r.blindspot.ui.map.MapMove.To(h.camera.pos, 16.0) },
                        )
                        Rule()
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.plan_planned_on_phone, "%.1f".format(plan.elapsedMs / 1000.0)), style = Type.small, color = Tokens.label)
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun OptionCard(o: RouteOption, selected: Boolean, units: Units, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val speech = optionSpeech(ctx, o)
    val state = stringResource(if (selected) R.string.plan_selected else R.string.plan_not_selected)
    Column(
        Modifier.fillMaxWidth().background(if (selected) Tokens.ink3 else Tokens.ink2)
            .border(if (selected) 2.dp else 1.dp, if (selected) Tokens.accent else Tokens.line)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = speech; stateDescription = state }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).border(1.5.dp, if (selected) Tokens.accentBright else Tokens.paper).padding(3.dp)) { if (selected) Box(Modifier.fillMaxSize().background(Tokens.accentBright)) }
            Spacer(Modifier.width(10.dp))
            Text(optionName(ctx, o.kind).uppercase(java.util.Locale.getDefault()), style = Type.label, color = if (selected) Tokens.accentBright else Tokens.paper, modifier = Modifier.weight(1f))
            Text(if (!o.withinBudget) stringResource(R.string.plan_over_budget) else "", style = Type.label, color = Tokens.dataSlow)
        }
        Spacer(Modifier.height(8.dp))
        // Wraps rather than clips when a long detour makes the numbers wide ("1 h 12 min", "+200%").
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Readout(stringResource(R.string.plan_readout_cameras), o.cameras.toString(), valueColor = if (o.cameras == 0) Tokens.bone else Tokens.danger)
            Readout(stringResource(R.string.plan_readout_time), Format.duration(o.route.durationS))
            Readout(stringResource(R.string.plan_readout_distance), Format.distance(o.route.distanceM, units))
            if (o.kind != OptionKind.FASTEST) Readout(stringResource(R.string.plan_readout_extra), if (o.extraS > 30) "+" + Format.pct(o.extraPct) else "—")
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.plan_exposure_line, exposureName(ctx, o.exposure).uppercase(java.util.Locale.getDefault()), o.proximityPenalty.toInt()), style = Type.label, color = when (o.exposure) {
            Exposure.LOW -> Tokens.paper; Exposure.MEDIUM -> Tokens.paper; Exposure.HIGH -> Tokens.danger; Exposure.EXTREME -> Tokens.danger
        })
    }
}

@Composable
private fun RouteOptions(vm: HomeVm, s: AppSettings) {
    val scope = vm.viewModelScope
    var ft by remember(s.rangeFt) { mutableFloatStateOf(s.rangeFt.toFloat()) }
    Column(Modifier.padding(top = 12.dp).border(1.dp, Tokens.line).padding(12.dp)) {
        Row { Label(stringResource(R.string.plan_camera_distance), Modifier.weight(1f)); Text(Format.feet(ft.toInt(), s.units), style = Type.num(14.sp), color = Tokens.bone) }
        BsSlider(ft, { ft = (Math.round(it / 10f) * 10).toFloat() }, ZoneSettings.RANGE_FT.first.toFloat()..ZoneSettings.RANGE_FT.last.toFloat(), steps = 46, label = stringResource(R.string.plan_camera_distance),
            onDone = { scope.launch { vm.g.settings.update { it.copy(rangeFt = ft.toInt()) }; vm.replan() } })
        ToggleRow(stringResource(R.string.plan_directional_zones), s.directional, { v -> scope.launch { vm.g.settings.update { it.copy(directional = v) }; vm.replan() } },
            subtitle = if (s.directional) stringResource(R.string.plan_directional_on) else stringResource(R.string.plan_directional_off))
        Label(stringResource(R.string.plan_detour_budget))
        Spacer(Modifier.height(6.dp))
        Segmented(listOf(15 to "+15%", 30 to "+30%", 60 to "+60%", -1 to stringResource(R.string.plan_no_limit)), s.budgetPct ?: -1, { v ->
            scope.launch { vm.g.settings.update { it.copy(budgetPct = v.takeIf { it > 0 }, budgetMin = if (v > 0) it.budgetMin ?: 20 else null) }; vm.replan() }
        })
        Spacer(Modifier.height(4.dp))
        Text(if (s.budgetPct == null) stringResource(R.string.plan_budget_none) else stringResource(R.string.plan_budget_line, s.budgetPct, s.budgetMin ?: 20), style = Type.small, color = Tokens.label)
        ToggleRow(stringResource(R.string.plan_avoid_minor_roads), s.avoidMinorRoads, { v -> scope.launch { vm.g.settings.update { it.copy(avoidMinorRoads = v) }; vm.replan() } })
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
                BsButton(stringResource(R.string.common_try_again), { vm.replan(0) }, kind = ButtonKind.SECONDARY)
                if (s.budgetPct != null) BsButton(stringResource(R.string.plan_no_detour_limit), { scope.launch { vm.g.settings.update { it.copy(budgetPct = null, budgetMin = null) }; vm.replan(0) } }, kind = ButtonKind.GHOST)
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
            BsButton(stringResource(R.string.home_plan_route), vm::startPlanning, Modifier.weight(1f), icon = Icons.Outlined.Directions)
            BsButton(stringResource(R.string.free_drive), { NavService.send(ctx, NavService.ACTION_FREE_DRIVE); go(Routes.NAVIGATE) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.DirectionsCar)
        }
        Spacer(Modifier.height(12.dp))
        val home = saved.firstOrNull { it.kind == PlaceKind.HOME }
        val work = saved.firstOrNull { it.kind == PlaceKind.WORK }
        val homeName = stringResource(R.string.home_place_home)
        val workName = stringResource(R.string.home_place_work)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlaceTile(homeName, home, Icons.Outlined.Home, Modifier.weight(1f)) { p -> vm.directionsTo(p.pos(), homeName) }
            PlaceTile(workName, work, Icons.Outlined.Work, Modifier.weight(1f)) { p -> vm.directionsTo(p.pos(), workName) }
        }
        val favs = saved.filter { it.kind == PlaceKind.FAVOURITE }
        if (favs.isNotEmpty()) {
            LabelRule(stringResource(R.string.home_saved))
            favs.forEach { p -> PlaceRow(p, Icons.Outlined.Bookmark, vm) }
        }
        LabelRule(stringResource(R.string.home_recent))
        if (recents.isEmpty()) Text(stringResource(R.string.home_recents_empty), style = Type.small, color = Tokens.label, modifier = Modifier.padding(vertical = 8.dp))
        recents.take(8).forEach { p -> PlaceRow(p, Icons.Outlined.History, vm) }
        Spacer(Modifier.height(16.dp))
    }
}

private fun Place.pos() = dev.nullsect0r.blindspot.core.geo.LatLon(lat, lon)

@Composable
private fun PlaceTile(label: String, p: Place?, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onGo: (Place) -> Unit) {
    val cd = if (p != null) stringResource(R.string.home_place_cd, label, p.name) else stringResource(R.string.home_place_unset_cd, label)
    Column(
        modifier.border(1.dp, Tokens.line).clickable(enabled = p != null) { p?.let(onGo) }.padding(12.dp).heightIn(min = 56.dp)
            .semantics { contentDescription = cd },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(18.dp), tint = Tokens.paper); Spacer(Modifier.width(8.dp)); Label(label) }
        Text(p?.name ?: stringResource(R.string.home_not_set), style = Type.small, color = if (p != null) Tokens.bone else Tokens.label, maxLines = 1)
    }
}

@Composable
private fun PlaceRow(p: Place, icon: androidx.compose.ui.graphics.vector.ImageVector, vm: HomeVm) {
    ListRow(p.name, subtitle = p.detail, icon = icon, onClick = { vm.directionsTo(p.pos(), p.name) }) {
        BsIconButton(Icons.Outlined.Close, stringResource(R.string.home_remove_place, p.name), { vm.viewModelScope.launch { vm.g.db.places().delete(p.id) } }, filled = false, tint = Tokens.label)
    }
    Rule()
}

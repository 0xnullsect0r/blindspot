package dev.nullsect0r.blindspot.car.auto

import androidx.compose.material.icons.outlined.Flag
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.GpsNotFixed
import androidx.compose.material.icons.outlined.Search
import dev.nullsect0r.blindspot.data.PlaceKind
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Place
import android.graphics.Rect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.nav.AlertLevel
import dev.nullsect0r.blindspot.core.nav.CameraAlert
import dev.nullsect0r.blindspot.core.nav.NavProgress
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.nav.ManeuverBanner
import dev.nullsect0r.blindspot.ui.theme.BsButton
import dev.nullsect0r.blindspot.ui.theme.BsIconButton
import dev.nullsect0r.blindspot.ui.theme.ButtonKind
import dev.nullsect0r.blindspot.ui.theme.Chip
import dev.nullsect0r.blindspot.ui.theme.Readout
import dev.nullsect0r.blindspot.ui.theme.Tokens
import dev.nullsect0r.blindspot.ui.theme.Type

/**
 * How much of the car's screen the HUD may take. The "where to" panel is about [PANEL_DP] tall and at least
 * [MIN_PANEL_W_DP] wide (in the HUD's dp, after [CAR_SCALE]); where it would cover more than half of the
 * visible map in either direction, it folds into one button in the bottom-left. Android Auto shrinks the
 * visible area when its sidebar or media card is open, so the same car can switch between the two.
 */
object CarLayout {
    const val PANEL_DP = 260f
    const val MIN_PANEL_W_DP = 280f

    fun compact(visibleWDp: Float, visibleHDp: Float): Boolean = PANEL_DP > visibleHDp / 2 || MIN_PANEL_W_DP > visibleWDp / 2
}

/** Everything the car HUD shows, read from the shared navigation state. */
data class CarHudState(
    val mode: Mode,
    val progress: NavProgress?,
    val option: RouteOption?,
    val destName: String?,
    val alert: CameraAlert?,
    val rerouting: Boolean,
    val muted: Boolean,
    val units: Units,
    val camerasWithinMile: Int,
    val following: Boolean,
    val overview: Boolean,
    /** Home, Work, saved and recent places, for the Destinations panel. */
    val places: List<CarPlace> = emptyList(),
    val showPlaces: Boolean = false,
    /** The planned options (Fastest / Fewest cameras / Balanced), for the preview. */
    val options: List<RouteOption> = emptyList(),
    /** No position yet (and how many satellites are in use). */
    val noFix: Boolean = false,
    val satellites: Int = 0,
    /** No state downloaded on the phone: nothing to route on. */
    val noPacks: Boolean = false,
    val speedMps: Double? = null,
)

/** A place the car can start a trip to. */
data class CarPlace(val title: String, val detail: String?, val lat: Double, val lon: Double, val kind: PlaceKind)

/** What the car's buttons do (the screen wires them to the navigator). */
interface CarHudActions {
    fun mute()
    fun end()
    fun start()
    fun clear()
    fun freeDrive()
    fun zoom(delta: Double)
    fun recenter()
    fun toggleOverview()
    fun toggleDestinations()
    fun go(p: CarPlace)
    fun search()
    fun select(kind: dev.nullsect0r.blindspot.core.avoid.OptionKind)
}

/**
 * Blindspot's own interface on the car's main screen, in the app's style (Plex Mono, square corners, the
 * phone's maneuver banner and alert): Android Auto's generic cards are not used. It stays inside the part
 * of the screen the car leaves visible.
 */
@Composable
fun CarHud(st: CarHudState, visible: Rect?, act: CarHudActions, onPanel: (Rect) -> Unit = {}, onBanner: (Rect?) -> Unit = {}) {
    val d = LocalDensity.current
    val inset = with(d) { visible?.let { listOf(it.left.toDp(), it.top.toDp()) } } ?: listOf(0.dp, 0.dp)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = with(d) { visible?.width()?.toDp() } ?: maxWidth
        val h = with(d) { visible?.height()?.toDp() } ?: maxHeight
        Box(Modifier.padding(start = inset[0], top = inset[1]).size(w, h).padding(12.dp)) {
            val panelW: Dp = (w * 0.5f).coerceIn(280.dp, 440.dp)
            val compact = CarLayout.compact(w.value, h.value)
            // Opened by the compact button; folds again whenever the trip state changes (a destination was picked).
            var expanded by remember(st.mode) { mutableStateOf(false) }
            // Top-left: the camera alert over the next maneuver (or the free-drive / arrived banner).
            // Android Auto keeps its one required control (the app icon) in a corner, and its visible area cuts a
            // whole band for it. When the icon is on the right (visible area starts at the top-left), the banner
            // takes the true top-left corner; when it's on the left, the banner sits right beside it.
            val iconOnLeft = (visible?.left ?: 0) > with(d) { 40.dp.roundToPx() }
            Column(Modifier.align(Alignment.TopStart).offset(y = if (iconOnLeft) 0.dp else -inset[1]).widthIn(max = panelW)
                .onGloballyPositioned { c -> val b = c.boundsInRoot(); onBanner(if (b.height < 2f) null else Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())) },
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(st.alert != null, enter = slideInVertically(tween(200)) { -it }, exit = slideOutVertically(tween(200)) { -it }) {
                    st.alert?.let { AlertCard(it, st.units) }
                }
                when (st.mode) {
                    Mode.NAVIGATING, Mode.ARRIVED -> ManeuverBanner(st.progress?.next ?: st.progress?.step, st.progress?.toManeuverM, st.progress?.afterNext, st.units, st.mode == Mode.ARRIVED)
                    Mode.FREEDRIVE -> Row(Modifier.fillMaxWidth().background(Tokens.ink).border(1.dp, Tokens.line).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.DirectionsCar, null, Modifier.size(28.dp), tint = Tokens.bone); Spacer(Modifier.width(12.dp))
                        Column { Text(stringResource(R.string.free_drive), style = Type.h2, color = Tokens.bone); Text(stringResource(R.string.nav_free_drive_sub), style = Type.small, color = Tokens.paper) }
                    }
                    else -> {}
                }
                if (st.rerouting) Chip(stringResource(R.string.nav_rerouting), icon = Icons.Outlined.Refresh, color = Tokens.bone)
                if (st.noFix) dev.nullsect0r.blindspot.ui.theme.Banner(pluralStringResource(R.plurals.nav_waiting_gps, st.satellites, st.satellites), Icons.Outlined.GpsNotFixed)
                if (st.noPacks) dev.nullsect0r.blindspot.ui.theme.Banner(stringResource(R.string.car_no_packs), Icons.Outlined.Map, tone = Tokens.dataSlow)
            }

            // Right edge: zoom and recenter / overview.
            // Top right: the speed limit, as on the phone (red edge when over it).
            st.progress?.speedLimitKmh?.takeIf { st.mode == Mode.NAVIGATING }?.let { lim ->
                val over = (st.speedMps ?: 0.0) * 3.6 > lim + 3
                Column(Modifier.align(Alignment.TopEnd).background(Tokens.bone).border(3.dp, if (over) Tokens.danger else Tokens.ink).padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.nav_limit), style = Type.label, color = Tokens.ink)
                    Text(Format.speedLimit(lim, st.units), style = Type.num(24.sp), color = Tokens.ink)
                }
            }
            Column(Modifier.align(Alignment.CenterEnd), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BsIconButton(Icons.Outlined.Add, stringResource(R.string.home_zoom_in), { act.zoom(1.0) })
                BsIconButton(Icons.Outlined.Remove, stringResource(R.string.home_zoom_out), { act.zoom(-1.0) })
                if (st.mode == Mode.NAVIGATING) BsIconButton(if (st.overview) Icons.Outlined.Navigation else Icons.Outlined.ZoomOutMap,
                    if (st.overview) stringResource(R.string.nav_follow) else stringResource(R.string.nav_overview), { act.toggleOverview() }, active = st.overview)
                if (!st.following) BsIconButton(Icons.Outlined.MyLocation, stringResource(R.string.car_recenter), { act.recenter() })
            }

            // Bottom-left: the trip readouts and the controls, like the phone's bottom bar.
            // (anchored to the screen's left edge: the visible area starts right of the car's Destinations button,
            // which only sits at the top)
            Column(Modifier.align(Alignment.BottomStart).offset(x = -inset[0]).widthIn(max = panelW)
                // Its place on the screen, so the map keeps the route and the car clear of it.
                .onGloballyPositioned { c -> val b = c.boundsInRoot(); onPanel(Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())) }
                .background(Tokens.ink).border(1.dp, Tokens.line).padding(12.dp)) {
                when (st.mode) {
                    Mode.NAVIGATING -> {
                        st.progress?.let { p ->
                            // Wraps on a narrow panel rather than running the numbers together.
                            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Readout(stringResource(R.string.nav_arrive), eta(p.remainingS), size = 20.dp)
                                Readout(stringResource(R.string.nav_time), Format.duration(p.remainingS), size = 20.dp)
                                Readout(stringResource(R.string.nav_left), Format.distance(p.remainingM, st.units), size = 20.dp)
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Controls(st, act)
                    }
                    Mode.FREEDRIVE -> {
                        Readout(stringResource(R.string.nav_cameras_within_mile), st.camerasWithinMile.toString(), size = 20.dp)
                        Spacer(Modifier.height(10.dp))
                        Controls(st, act)
                    }
                    Mode.ARRIVED -> BsButton(stringResource(R.string.car_done), act::end, Modifier.fillMaxWidth())
                    Mode.PREVIEW -> st.option?.let { o ->
                        Text(st.destName?.let { stringResource(R.string.car_route_to, it) } ?: stringResource(R.string.car_route), style = Type.h3, color = Tokens.bone, maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        // The options as on the phone: tap one to choose it; the chosen one is outlined in the accent.
                        (st.options.ifEmpty { listOf(o) }).forEach { opt ->
                            val chosen = opt.kind == o.kind
                            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).border(if (chosen) 2.dp else 1.dp, if (chosen) Tokens.accentBright else Tokens.line)
                                .clickable { act.select(opt.kind) }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(optionLabel(opt.kind), style = Type.label, color = if (chosen) Tokens.accentBright else Tokens.paper, modifier = Modifier.weight(1f))
                                Text(opt.cameras.toString(), style = Type.num(18.sp), color = if (opt.cameras == 0) Tokens.bone else Tokens.danger)
                                Icon(Icons.Outlined.Videocam, null, Modifier.padding(start = 4.dp, end = 12.dp).size(18.dp), tint = Tokens.label)
                                Text(Format.duration(opt.route.durationS), style = Type.num(18.sp), color = Tokens.bone)
                            }
                        }
                        Text(Format.distance(o.route.distanceM, st.units), style = Type.small, color = Tokens.label)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BsButton(stringResource(R.string.plan_start), act::start, Modifier.weight(1f), icon = Icons.Outlined.Navigation)
                            BsButton(stringResource(R.string.car_clear), act::clear, kind = ButtonKind.SECONDARY)
                        }
                    }
                    // A small screen (or one shared with Android Auto's media card) keeps the map: one button that
                    // opens the panel and a control on the panel that folds it back.
                    else -> if (compact && !expanded && !st.showPlaces) {
                        BsButton(stringResource(R.string.car_where_to), { expanded = true }, icon = Icons.Outlined.Search, dense = true)
                    } else if (st.showPlaces) Destinations(st, act, if (compact) 3 else 6) else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (compact) Row(verticalAlignment = Alignment.CenterVertically) {
                            dev.nullsect0r.blindspot.ui.theme.Label(stringResource(R.string.car_where_to), Modifier.weight(1f))
                            BsIconButton(Icons.Outlined.Close, stringResource(R.string.common_close), { expanded = false }, filled = false)
                        }
                        // Where to: search (dictation any time, keyboard while parked), then saved places, then free drive.
                        BsButton(stringResource(R.string.car_search), act::search, Modifier.fillMaxWidth(), icon = Icons.Outlined.Search)
                        val quick = st.places.filter { it.kind != PlaceKind.RECENT }.take(2)
                        if (quick.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            quick.forEach { p -> BsButton(placeTitle(p), { act.go(p) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = placeIcon(p.kind), dense = true) }
                        }
                        // Side by side where there's room; stacked on a narrow (split-screen) map so neither label is cut.
                        if (panelW >= 340.dp) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BsButton(stringResource(R.string.car_destinations), act::toggleDestinations, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.Place, dense = true)
                            BsButton(stringResource(R.string.free_drive), act::freeDrive, Modifier.weight(1f), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.DirectionsCar, dense = true)
                        } else {
                            BsButton(stringResource(R.string.car_destinations), act::toggleDestinations, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.Place, dense = true)
                            BsButton(stringResource(R.string.free_drive), act::freeDrive, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.DirectionsCar, dense = true)
                        }
                    }
                }
            }
        }
    }
}

/** Saved and recent places in the app's style: numbered-free rows on rules, a close control on the label. */
@Composable
private fun Destinations(st: CarHudState, act: CarHudActions, rows: Int) = Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
        dev.nullsect0r.blindspot.ui.theme.Label(stringResource(R.string.car_destinations), Modifier.weight(1f))
        BsIconButton(Icons.Outlined.Close, stringResource(R.string.common_close), act::toggleDestinations, filled = false)
    }
    BsButton(stringResource(R.string.car_search), act::search, Modifier.fillMaxWidth().padding(bottom = 6.dp), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.Search, dense = true)
    if (st.places.isEmpty()) Text(stringResource(R.string.car_no_destinations), style = Type.small, color = Tokens.paper, modifier = Modifier.padding(vertical = 8.dp))
    st.places.take(rows).forEach { p ->
        dev.nullsect0r.blindspot.ui.theme.Rule()
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { act.go(p) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(placeIcon(p.kind), null, Modifier.size(22.dp), tint = Tokens.paper)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(placeTitle(p), style = Type.body, color = Tokens.bone, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                p.detail?.let { Text(it, style = Type.small, color = Tokens.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
            }
        }
    }
}

private fun placeIcon(k: PlaceKind) = when (k) { PlaceKind.HOME -> Icons.Outlined.Home; PlaceKind.WORK -> Icons.Outlined.Work; PlaceKind.RECENT -> Icons.Outlined.History; else -> Icons.Outlined.Place }

/** Home and Work by their role; everything else by the name it was saved under ("School"). */
@Composable
private fun optionLabel(k: dev.nullsect0r.blindspot.core.avoid.OptionKind) = when (k) {
    dev.nullsect0r.blindspot.core.avoid.OptionKind.FASTEST -> stringResource(R.string.plan_option_fastest)
    dev.nullsect0r.blindspot.core.avoid.OptionKind.FEWEST -> stringResource(R.string.plan_option_fewest)
    else -> stringResource(R.string.plan_option_balanced)
}

@Composable
private fun placeTitle(p: CarPlace) = when (p.kind) {
    PlaceKind.HOME -> stringResource(R.string.home_place_home)
    PlaceKind.WORK -> stringResource(R.string.home_place_work)
    else -> p.title
}

@Composable
private fun Controls(st: CarHudState, act: CarHudActions) = Row(verticalAlignment = Alignment.CenterVertically) {
    BsIconButton(if (st.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
        if (st.muted) stringResource(R.string.unmute) else stringResource(R.string.mute), act::mute, active = st.muted)
    Spacer(Modifier.weight(1f))
    BsButton(stringResource(R.string.end), act::end, kind = ButtonKind.DANGER)
}

/** The phone's camera alert card. */
@Composable
fun AlertCard(a: CameraAlert, units: Units) {
    val near = a.level == AlertLevel.NEAR
    Row(Modifier.fillMaxWidth().background(if (near) Tokens.danger else Tokens.ink2).border(2.dp, Tokens.danger).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val fg = if (near) Tokens.ink else Tokens.bone
        Icon(Icons.Outlined.Videocam, null, Modifier.size(30.dp), tint = fg)
        Spacer(Modifier.width(12.dp))
        Column {
            Text((a.camera.brand ?: stringResource(R.string.nav_camera)) + if (a.unavoidable) " · " + stringResource(R.string.nav_unavoidable) else "", style = Type.h3, color = fg)
            Text(if (near) stringResource(R.string.nav_alert_ahead) else stringResource(R.string.nav_alert_in, Format.distance(a.distanceM, units)), style = Type.num(18.sp), color = fg)
        }
    }
}

/**
 * The cluster's own readout, in the app's style: the next turn across the top (icon, distance, road) and the
 * arrival line at the bottom, kept inside the area the car leaves free beside its gauges.
 */
@Composable
fun ClusterHud(st: CarHudState, visible: Rect?) {
    val d = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val left = with(d) { visible?.left?.toDp() } ?: 0.dp
        val top = with(d) { visible?.top?.toDp() } ?: 0.dp
        val w = with(d) { visible?.width()?.toDp() } ?: maxWidth
        val h = with(d) { visible?.height()?.toDp() } ?: maxHeight
        Box(Modifier.padding(start = left, top = top).size(w, h).padding(8.dp)) {
            val p = st.progress
            if (st.mode == Mode.NAVIGATING && p != null) {
                val next = p.next ?: p.step
                Row(Modifier.align(Alignment.TopCenter).background(Tokens.ink).border(1.dp, Tokens.line).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(dev.nullsect0r.blindspot.ui.nav.maneuverIcon(next), null, Modifier.size(30.dp), tint = Tokens.bone)
                    Spacer(Modifier.width(10.dp))
                    Text(Format.distance(p.toManeuverM, st.units), style = Type.num(22.sp), color = Tokens.bone)
                    val road = listOfNotNull(next.ref, next.name).joinToString(" · ")
                    if (road.isNotBlank()) { Spacer(Modifier.width(10.dp)); Text(road, style = Type.body, color = Tokens.paper, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                }
                Row(Modifier.align(Alignment.BottomCenter).background(Tokens.ink).border(1.dp, Tokens.line).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text("${eta(p.remainingS)} · ${Format.duration(p.remainingS)} · ${Format.distance(p.remainingM, st.units)}", style = Type.num(16.sp), color = Tokens.bone, maxLines = 1, softWrap = false)
                }
            }
            st.alert?.let { a -> Box(Modifier.align(Alignment.CenterStart).widthIn(max = w * 0.45f)) { AlertCard(a, st.units) } }
            if (st.mode == Mode.ARRIVED) Row(Modifier.align(Alignment.TopCenter).background(Tokens.ink).border(1.dp, Tokens.line).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Flag, null, Modifier.size(26.dp), tint = Tokens.bone); Spacer(Modifier.width(10.dp))
                Text(st.destName ?: stringResource(R.string.nav_arrived), style = Type.h3, color = Tokens.bone, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (st.mode == Mode.FREEDRIVE) Row(Modifier.align(Alignment.TopCenter).background(Tokens.ink).border(1.dp, Tokens.line).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.free_drive), style = Type.h3, color = Tokens.bone)
            }
        }
    }
}

private fun eta(remainingS: Double): String {
    val t = System.currentTimeMillis() + (remainingS * 1000).toLong()
    return java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(t))
}

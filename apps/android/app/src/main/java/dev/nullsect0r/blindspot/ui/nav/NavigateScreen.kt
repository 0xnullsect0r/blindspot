package dev.nullsect0r.blindspot.ui.nav

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.nav.AlertLevel
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.nav.NavService
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.map.BsMap
import dev.nullsect0r.blindspot.ui.map.MapData
import dev.nullsect0r.blindspot.ui.map.MapMove
import dev.nullsect0r.blindspot.ui.map.RouteLine
import dev.nullsect0r.blindspot.ui.theme.*

@Composable
fun NavigateScreen(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val st = g.nav
    val mode by st.mode.collectAsStateWithLifecycle()
    val opt by st.option.collectAsStateWithLifecycle()
    val p by st.progress.collectAsStateWithLifecycle()
    val fix by st.fix.collectAsStateWithLifecycle()
    val alert by st.alert.collectAsStateWithLifecycle()
    val rerouting by st.rerouting.collectAsStateWithLifecycle()
    val muted by st.muted.collectAsStateWithLifecycle()
    val waiting by st.gpsWaiting.collectAsStateWithLifecycle()
    val sats by st.satellites.collectAsStateWithLifecycle()
    val noTts by st.noTts.collectAsStateWithLifecycle()
    val s by g.settings.state.collectAsStateWithLifecycle()
    val packs by g.packs.installed.collectAsStateWithLifecycle()
    val cams by g.cameras.set.collectAsStateWithLifecycle()
    val navStops by st.stops.collectAsStateWithLifecycle()
    var overview by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf<MapMove?>(null) }
    val m = LocalMotion.current

    LaunchedEffect(mode) { if (mode == Mode.IDLE || mode == Mode.PREVIEW) onExit() }

    Box(Modifier.fillMaxSize().background(Tokens.ink)) {
        BsMap(
            MapData(
                style = if (s.autoNight && isNight()) dev.nullsect0r.blindspot.data.MapStyle.NIGHT else s.mapStyle,
                pmtiles = packs.map { g.packs.file(it.region, "basemap.pmtiles") }.filter { it.exists() },
                cameras = cams.cameras, zones = s.zones(), showCameras = s.showCameras, showCones = s.showCones,
                routes = opt?.let { listOf(RouteLine(it.kind, it.route.points, true)) } ?: emptyList(),
                routeCameraIds = opt?.hits?.map { it.camera.id }?.toSet() ?: emptySet(),
                stops = navStops.drop(1),
                me = fix, follow = !overview,
                sightings = dev.nullsect0r.blindspot.ghostkit.GhostKitLink.sightings.collectAsStateWithLifecycle().value,
            ),
            move, Modifier.fillMaxSize(),
        )

        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            // Camera alert slides from the top (written, spoken and haptic).
            AnimatedVisibility(alert != null, enter = slideInVertically(tween(m.medium)) { -it }, exit = slideOutVertically(tween(m.medium)) { -it }) {
                val a = alert
                if (a != null) Row(
                    Modifier.fillMaxWidth().background(if (a.level == AlertLevel.NEAR) Tokens.danger else Tokens.ink2).border(2.dp, Tokens.danger).padding(16.dp)
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val fg = if (a.level == AlertLevel.NEAR) Tokens.ink else Tokens.bone
                    Icon(Icons.Outlined.Videocam, null, Modifier.size(32.dp), tint = fg)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text((a.camera.brand ?: stringResource(R.string.nav_camera)) + if (a.unavoidable) " · " + stringResource(R.string.nav_unavoidable) else "", style = Type.h3, color = fg)
                        Text(if (a.level == AlertLevel.NEAR) stringResource(R.string.nav_alert_ahead) else stringResource(R.string.nav_alert_in, Format.distance(a.distanceM, s.units)), style = Type.num(20.sp), color = fg)
                    }
                }
            }
            val gk by dev.nullsect0r.blindspot.ghostkit.GhostKitLink.alert.collectAsStateWithLifecycle()
            gk?.let { dev.nullsect0r.blindspot.ghostkit.GhostKitAlertRow(it) }
            if (mode == Mode.NAVIGATING || mode == Mode.ARRIVED) ManeuverBanner(p?.next ?: p?.step, p?.toManeuverM, p?.afterNext, s.units, mode == Mode.ARRIVED)
            if (mode == Mode.FREEDRIVE) Row(Modifier.fillMaxWidth().background(Tokens.ink).border(1.dp, Tokens.line).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.DirectionsCar, null, Modifier.size(28.dp), tint = Tokens.bone); Spacer(Modifier.width(12.dp))
                Column { Text(stringResource(R.string.free_drive), style = Type.h2, color = Tokens.bone); Text(stringResource(R.string.nav_free_drive_sub), style = Type.small, color = Tokens.paper) }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rerouting) Chip(stringResource(R.string.nav_rerouting), icon = Icons.Outlined.Refresh, color = Tokens.bone)
                if (waiting) Banner(pluralStringResource(R.plurals.nav_waiting_gps, sats, sats), Icons.Outlined.GpsNotFixed)
                if (noTts) Banner(stringResource(R.string.nav_no_tts), Icons.Outlined.VoiceOverOff, action = stringResource(R.string.nav_get_it),
                    onAction = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.github.olga_yakovleva.rhvoice.android/"))) })
            }
        }

        // Speed and limit, bottom-left above the bar.
        if (s.showSpeed) Row(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 170.dp).navigationBarsPadding(), verticalAlignment = Alignment.Bottom) {
            val speedCd = stringResource(R.string.nav_speed_cd, fix?.speedMps?.let { Format.speed(it, s.units) } ?: stringResource(R.string.nav_speed_unknown), Format.speedUnit(s.units))
            Column(Modifier.background(Tokens.ink2).border(1.dp, Tokens.line).padding(10.dp).semantics { contentDescription = speedCd }) {
                Text(fix?.speedMps?.let { Format.speed(it, s.units) } ?: "–", style = Type.num(30.sp), color = Tokens.bone)
                Label(Format.speedUnit(s.units))
            }
            p?.speedLimitKmh?.let { lim ->
                Spacer(Modifier.width(8.dp))
                val over = (fix?.speedMps ?: 0.0) * 3.6 > lim + 3
                val limitCd = stringResource(R.string.nav_speed_limit_cd, Format.speedLimit(lim, s.units))
                Column(Modifier.background(Tokens.bone).border(3.dp, if (over) Tokens.danger else Tokens.ink).padding(horizontal = 10.dp, vertical = 6.dp).semantics { contentDescription = limitCd },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.nav_limit), style = Type.label, color = Tokens.ink)
                    Text(Format.speedLimit(lim, s.units), style = Type.num(26.sp), color = Tokens.ink)
                }
            }
        }

        // Bottom bar: readouts on one row, actions on the next (fits 200% font scale).
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Tokens.ink).border(1.dp, Tokens.line).navigationBarsPadding().padding(12.dp)) {
            if (mode == Mode.NAVIGATING && p != null) {
                Row(Modifier.fillMaxWidth()) {
                    Readout(stringResource(R.string.nav_arrive), eta(p!!.remainingS), Modifier.weight(1f), size = 20.dp)
                    Readout(stringResource(R.string.nav_time), Format.duration(p!!.remainingS), Modifier.weight(1f), size = 20.dp)
                    Readout(stringResource(R.string.nav_left), Format.distance(p!!.remainingM, s.units), Modifier.weight(1f), size = 20.dp)
                }
                Spacer(Modifier.height(10.dp))
            } else if (mode == Mode.FREEDRIVE) {
                val near = fix?.let { f -> cams.index.camerasNear(f.pos, 1609.0).size } ?: 0
                Readout(stringResource(R.string.nav_cameras_within_mile), near.toString(), size = 20.dp)
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BsIconButton(if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, if (muted) stringResource(R.string.unmute) else stringResource(R.string.mute), { NavService.send(ctx, NavService.ACTION_MUTE) }, active = muted)
                Spacer(Modifier.width(8.dp))
                if (mode == Mode.NAVIGATING) {
                    BsIconButton(if (overview) Icons.Outlined.Navigation else Icons.Outlined.ZoomOutMap, if (overview) stringResource(R.string.nav_follow) else stringResource(R.string.nav_overview), {
                        overview = !overview
                        if (overview) opt?.let { move = MapMove.Fit(BBox.of(it.route.points), bottomDp = 160) }
                    })
                    Spacer(Modifier.width(8.dp))
                }
                Spacer(Modifier.weight(1f))
                BsButton(stringResource(R.string.end), { NavService.stop(ctx); onExit() }, kind = ButtonKind.DANGER)
            }
        }
    }
}

private fun isNight(): Boolean { val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY); return h >= 20 || h < 6 }

private fun eta(remainingS: Double): String {
    val t = System.currentTimeMillis() + (remainingS * 1000).toLong()
    return java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(t))
}

fun maneuverIcon(s: Step?): ImageVector = when {
    s == null -> Icons.Outlined.Navigation
    s.type == "arrive" -> Icons.Outlined.Flag
    s.type == "roundabout" || s.type == "rotary" || s.type == "exit roundabout" -> Icons.Outlined.RotateRight
    s.modifier == "uturn" -> Icons.Outlined.UTurnLeft
    s.modifier == "sharp left" || s.modifier == "left" -> Icons.Outlined.TurnLeft
    s.modifier == "sharp right" || s.modifier == "right" -> Icons.Outlined.TurnRight
    s.modifier == "slight left" -> Icons.Outlined.TurnSlightLeft
    s.modifier == "slight right" -> Icons.Outlined.TurnSlightRight
    s.type == "merge" -> Icons.Outlined.Merge
    s.type == "fork" -> Icons.Outlined.ForkRight
    else -> Icons.Outlined.Straight
}

/** The maneuver banner: ≥ 40 sp distance in Plex Mono, the action and road; shifts rather than jumps. */
// The banner slides when the maneuver changes (the key); its content reads live distance, not the key.
@android.annotation.SuppressLint("UnusedContentLambdaTargetStateParameter")
@Composable
internal fun ManeuverBanner(step: Step?, distM: Double?, after: Step?, units: dev.nullsect0r.blindspot.data.Units, arrived: Boolean) {
    val m = LocalMotion.current
    AnimatedContent(step?.shapeIndex to arrived, transitionSpec = {
        (slideInHorizontally(tween(m.medium)) { it / 3 } + fadeIn(tween(m.medium))) togetherWith (slideOutHorizontally(tween(m.medium)) { -it / 3 } + fadeOut(tween(m.small)))
    }, label = "maneuver") { _ ->
        Column(Modifier.fillMaxWidth().background(Tokens.ink).border(1.dp, Tokens.line).padding(16.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }) {
            if (arrived) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Flag, null, Modifier.size(48.dp), tint = Tokens.bone); Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.nav_arrived), style = Type.h1, color = Tokens.bone)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(maneuverIcon(step), null, Modifier.size(56.dp), tint = Tokens.bone)
                    Spacer(Modifier.width(12.dp))
                    Text(distM?.let { Format.distance(it, units) } ?: "", style = Type.num(40.sp, androidx.compose.ui.text.font.FontWeight.Bold), color = Tokens.bone)
                }
                Text(step?.instruction ?: stringResource(R.string.nav_follow_route), style = Type.h3.copy(fontSize = 20.sp, lineHeight = 26.sp), color = Tokens.bone, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (step?.lanes?.isNotEmpty() == true) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    step.lanes.forEach { l ->
                        Box(Modifier.size(34.dp).border(1.dp, if (l.valid) Tokens.bone else Tokens.line), contentAlignment = Alignment.Center) {
                            Icon(laneIcon(l.indications.firstOrNull()), if (l.valid) stringResource(R.string.nav_lane_use) else stringResource(R.string.nav_lane_other), Modifier.size(22.dp), tint = if (l.valid) Tokens.bone else Tokens.muted)
                        }
                    }
                }
                if (after != null && after.type != "arrive") Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(stringResource(R.string.nav_then)); Spacer(Modifier.width(8.dp)); Icon(maneuverIcon(after), null, Modifier.size(20.dp), tint = Tokens.paper)
                    Spacer(Modifier.width(6.dp)); Text(after.name ?: after.ref ?: "", style = Type.small, color = Tokens.paper, maxLines = 1)
                }
            }
        }
    }
}

private fun laneIcon(i: String?): ImageVector = when (i) {
    "left", "sharp left" -> Icons.Outlined.TurnLeft
    "right", "sharp right" -> Icons.Outlined.TurnRight
    "slight left" -> Icons.Outlined.TurnSlightLeft
    "slight right" -> Icons.Outlined.TurnSlightRight
    "uturn" -> Icons.Outlined.UTurnLeft
    else -> Icons.Outlined.Straight
}


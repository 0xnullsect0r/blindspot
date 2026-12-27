package dev.nullsect0r.blindspot.ui.settings

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.AppIcon
import dev.nullsect0r.blindspot.BuildConfig
import dev.nullsect0r.blindspot.CrashLog
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.StoreUpdates
import dev.nullsect0r.blindspot.data.MapStyle
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.Routes
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val g = (ctx.applicationContext as App).graph
    val s by g.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun set(f: (dev.nullsect0r.blindspot.data.AppSettings) -> dev.nullsect0r.blindspot.data.AppSettings) { scope.launch { g.settings.update(f) } }
    var icon by remember { mutableStateOf(AppIcon.chosen(ctx)) }
    var advanced by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }

    Screen(stringResource(R.string.settings_title), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Section(stringResource(R.string.settings_section_appearance))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Label(stringResource(R.string.settings_map_style)); Spacer(Modifier.height(6.dp))
                Segmented(listOf(MapStyle.DARK to stringResource(R.string.settings_map_style_dark), MapStyle.NIGHT to stringResource(R.string.settings_map_style_night), MapStyle.SUNLIGHT to stringResource(R.string.settings_map_style_sunlight)), s.mapStyle, { v -> set { it.copy(mapStyle = v) } })
            }
            ToggleRow(stringResource(R.string.settings_auto_night), s.autoNight, { v -> set { it.copy(autoNight = v) } }, subtitle = stringResource(R.string.settings_auto_night_sub))
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Label(stringResource(R.string.settings_units)); Spacer(Modifier.height(6.dp))
                Segmented(listOf(Units.IMPERIAL to stringResource(R.string.settings_units_miles), Units.METRIC to stringResource(R.string.settings_units_km)), s.units, { v -> set { it.copy(units = v) } })
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Label(stringResource(R.string.settings_app_icon)); Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconChoice(AppIcon.DEFAULT, false, icon == AppIcon.DEFAULT, Modifier.weight(1f)) { AppIcon.request(ctx, it); icon = it }
                    IconChoice(AppIcon.LINE, true, icon == AppIcon.LINE, Modifier.weight(1f)) { AppIcon.request(ctx, it); icon = it }
                }
                Spacer(Modifier.height(6.dp))
                Text(if (icon != AppIcon.current(ctx)) stringResource(R.string.settings_app_icon_pending) else stringResource(R.string.settings_app_icon_themed), style = Type.small, color = Tokens.label)
            }

            Section(stringResource(R.string.settings_section_alerts))
            ToggleRow(stringResource(R.string.settings_camera_alerts), s.alertsOn, { v -> set { it.copy(alertsOn = v) } }, icon = Icons.Outlined.NotificationsActive)
            ToggleRow(stringResource(R.string.settings_voice), s.voiceOn, { v -> set { it.copy(voiceOn = v) } }, icon = Icons.Outlined.RecordVoiceOver)
            SliderRow(stringResource(R.string.settings_first_alert), s.alertFarFt, 500..3000, 100, { Format.feet(it, s.units) }) { v -> set { it.copy(alertFarFt = v) } }
            SliderRow(stringResource(R.string.settings_second_alert), s.alertNearFt, 100..1000, 50, { Format.feet(it, s.units) }) { v -> set { it.copy(alertNearFt = v) } }
            SliderRow(stringResource(R.string.settings_alert_volume), (s.alertVolume * 100).toInt(), 10..100, 10, { "$it%" }) { v -> set { it.copy(alertVolume = v / 100f) } }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Label(stringResource(R.string.settings_alert_sound)); Spacer(Modifier.height(6.dp))
                Segmented(listOf("chime" to stringResource(R.string.settings_sound_chime), "beep" to stringResource(R.string.settings_sound_beep), "none" to stringResource(R.string.settings_sound_none)), s.alertSound, { v -> set { it.copy(alertSound = v) } })
            }
            QuietHours(s.quietStartMin, s.quietEndMin) { a, b -> set { it.copy(quietStartMin = a, quietEndMin = b) } }
            val camSet by g.cameras.set.collectAsStateWithLifecycle()
            val brands = camSet.brands.take(8)
            if (brands.isNotEmpty()) {
                Text(stringResource(R.string.settings_brands), style = Type.bodyStrong, color = Tokens.bone, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                brands.forEach { b -> ToggleRow(b, b !in s.mutedBrands, { on -> set { it.copy(mutedBrands = if (on) it.mutedBrands - b else it.mutedBrands + b) } }) }
            }
            ToggleRow(stringResource(R.string.settings_show_speed), s.showSpeed, { v -> set { it.copy(showSpeed = v) } })
            // Only with Ghost Kit linked (docs/spec/navigation.md): alerts for its sightings on the route ahead.
            if (remember { dev.nullsect0r.blindspot.ghostkit.GhostKitLink.available(ctx) })
                ToggleRow(stringResource(R.string.settings_ghostkit_pin_alerts), s.ghostKitPinAlerts, { v -> set { it.copy(ghostKitPinAlerts = v) } },
                    subtitle = stringResource(R.string.settings_ghostkit_pin_alerts_sub), icon = Icons.Outlined.Visibility)

            Section(stringResource(R.string.settings_section_drive))
            BluetoothPicker(s.btAutoStartAddress, s.btAutoStartName) { addr, name -> set { it.copy(btAutoStartAddress = addr, btAutoStartName = name) } }

            Section(stringResource(R.string.settings_section_privacy))
            ToggleRow(stringResource(R.string.settings_trip_log), s.tripLogOn, { v -> set { it.copy(tripLogOn = v) } }, subtitle = stringResource(R.string.settings_trip_log_sub), icon = Icons.Outlined.Timeline)
            val res = ctx.resources
            SliderRow(stringResource(R.string.settings_keep_trips), s.tripRetentionDays, 7..365, 1, { res.getQuantityString(R.plurals.settings_days, it, it) }) { v -> set { it.copy(tripRetentionDays = v) } }
            ListRow(stringResource(R.string.settings_clear_recents), icon = Icons.Outlined.History, onClick = { scope.launch { g.db.places().clearRecents() } })
            Text(stringResource(R.string.settings_privacy_note),
                style = Type.small, color = Tokens.paper, modifier = Modifier.padding(16.dp))

            Section(stringResource(R.string.settings_section_camera_data))
            SliderRow(stringResource(R.string.settings_refresh_every), s.refreshHours, 1..24, 1, { res.getString(R.string.settings_hours_short, it) }) { v -> set { it.copy(refreshHours = v) } }
            ToggleRow(stringResource(R.string.settings_refresh_mobile), s.refreshOnMobile, { v -> set { it.copy(refreshOnMobile = v) } }, subtitle = stringResource(R.string.settings_refresh_mobile_sub))

            Section(stringResource(R.string.settings_section_car_display))
            ToggleRow(stringResource(R.string.settings_car_display), s.carDisplayOn, { v -> set { it.copy(carDisplayOn = v) } }, subtitle = stringResource(R.string.settings_car_display_sub))
            if (s.carDisplayOn) {
                val code by dev.nullsect0r.blindspot.car.CarDisplay.code.collectAsStateWithLifecycle()
                val addr by dev.nullsect0r.blindspot.car.CarDisplay.address.collectAsStateWithLifecycle()
                val n by dev.nullsect0r.blindspot.car.CarDisplay.clients.collectAsStateWithLifecycle()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (addr == null) Text(stringResource(R.string.settings_car_no_network), style = Type.small, color = Tokens.paper)
                    else {
                        Label(stringResource(R.string.settings_car_open_on)); Text("http://$addr:${dev.nullsect0r.blindspot.car.CarDisplay.PORT}", style = Type.num(16.sp), color = Tokens.bone)
                        Spacer(Modifier.height(8.dp)); Label(stringResource(R.string.settings_car_pairing_code)); Text(code, style = Type.num(28.sp), color = Tokens.bone)
                        Text(if (n == 0) stringResource(R.string.settings_car_none_connected) else pluralStringResource(R.plurals.settings_car_connected, n, n), style = Type.small, color = Tokens.label)
                        BsButton(stringResource(R.string.settings_car_new_code), { dev.nullsect0r.blindspot.car.CarDisplay.code.value = dev.nullsect0r.blindspot.car.CarDisplay.newCode() }, kind = ButtonKind.GHOST)
                    }
                }
            }

            Section(stringResource(R.string.settings_section_about))
            ListRow("Blindspot ${BuildConfig.VERSION_NAME}", subtitle = when (BuildConfig.STORE) { "play" -> "Google Play"; "fdroid" -> "F-Droid"; else -> "GitHub" }, icon = Icons.Outlined.Info,
                onClick = { if (++taps >= 7) advanced = true })
            ListRow(stringResource(R.string.settings_check_updates), icon = Icons.Outlined.SystemUpdate, onClick = { StoreUpdates.check(ctx, manual = true) })
            ListRow(stringResource(R.string.settings_source_code), icon = Icons.Outlined.Code, onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.REPO}"))) })
            ListRow(stringResource(R.string.settings_website), icon = Icons.Outlined.Public, onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.SITE))) })
            ListRow(stringResource(R.string.settings_notices), icon = Icons.Outlined.Gavel, onClick = { go(Routes.LICENSES) })
            if (CrashLog.file(ctx).exists()) ListRow(stringResource(R.string.settings_export_crash), subtitle = stringResource(R.string.settings_export_crash_sub), icon = Icons.Outlined.BugReport, onClick = {
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", CrashLog.file(ctx))
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), res.getString(R.string.settings_crash_log_chooser)))
            })
            if (advanced || s.packServer != BuildConfig.PACK_SERVER) {
                Section(stringResource(R.string.settings_section_advanced))
                var server by remember { mutableStateOf(s.packServer) }
                BsTextField(server, { server = it }, Modifier.padding(horizontal = 16.dp), label = stringResource(R.string.settings_pack_server), onIme = { set { it.copy(packServer = server.trim()) } })
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BsButton(stringResource(R.string.common_save), { set { it.copy(packServer = server.trim()) } }, kind = ButtonKind.SECONDARY)
                    BsButton(stringResource(R.string.settings_reset), { server = BuildConfig.PACK_SERVER; set { it.copy(packServer = BuildConfig.PACK_SERVER) } }, kind = ButtonKind.GHOST)
                }
                Text(stringResource(R.string.settings_pack_server_note), style = Type.small, color = Tokens.label, modifier = Modifier.padding(horizontal = 16.dp))
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable private fun Section(t: String) = LabelRule(t, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))

@Composable
private fun IconChoice(icon: AppIcon, line: Boolean, selected: Boolean, modifier: Modifier, onPick: (AppIcon) -> Unit) {
    Column(
        modifier.border(if (selected) 2.dp else 1.dp, if (selected) Tokens.accent else Tokens.line)
            .selectable(selected, role = Role.RadioButton) { onPick(icon) }.padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIconPreview(line, Modifier.size(64.dp))
        Spacer(Modifier.height(8.dp))
        Text(stringResource(icon.label), style = Type.small, color = if (selected) Tokens.accentBright else Tokens.bone)
    }
}

@Composable
private fun SliderRow(title: String, value: Int, range: IntRange, step: Int, show: (Int) -> String, onSet: (Int) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row { Text(title, style = Type.bodyStrong, color = Tokens.bone, modifier = Modifier.weight(1f)); Text(show(v.toInt()), style = Type.num(14.sp), color = Tokens.bone) }
        BsSlider(v, { v = (Math.round(it / step) * step).toFloat() }, range.first.toFloat()..range.last.toFloat(), steps = 0, label = title, onDone = { onSet(v.toInt()) })
    }
}

@Composable
private fun QuietHours(start: Int, end: Int, onSet: (Int, Int) -> Unit) {
    val on = start != end
    ToggleRow(stringResource(R.string.settings_quiet_hours), on, { v -> if (v) onSet(22 * 60, 7 * 60) else onSet(0, 0) }, subtitle = if (on) stringResource(R.string.settings_quiet_hours_on, "%02d:%02d – %02d:%02d".format(start / 60, start % 60, end / 60, end % 60)) else stringResource(R.string.settings_quiet_hours_off))
    if (on) {
        SliderRow(stringResource(R.string.settings_quiet_from), start / 60, 0..23, 1, { "%02d:00".format(it) }) { h -> onSet(h * 60, end) }
        SliderRow(stringResource(R.string.settings_quiet_until), end / 60, 0..23, 1, { "%02d:00".format(it) }) { h -> onSet(start, h * 60) }
    }
}

/** Car Bluetooth auto start (beyond FlockHopper): free drive starts when this device connects. */
@SuppressLint("MissingPermission")
@Composable
private fun BluetoothPicker(address: String?, name: String?, onSet: (String?, String?) -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; if (it) open = true }
    ListRow(stringResource(R.string.settings_bt_title), subtitle = name?.let { stringResource(R.string.settings_bt_when, it) } ?: stringResource(R.string.settings_bt_off), icon = Icons.Outlined.Bluetooth,
        onClick = { if (granted) open = !open else if (Build.VERSION.SDK_INT >= 31) perm.launch(android.Manifest.permission.BLUETOOTH_CONNECT) })
    if (open) {
        val bonded = runCatching { ctx.getSystemService(BluetoothManager::class.java).adapter?.bondedDevices?.toList() ?: emptyList() }.getOrDefault(emptyList())
        if (bonded.isEmpty()) Text(stringResource(R.string.settings_bt_none_paired), style = Type.small, color = Tokens.label, modifier = Modifier.padding(horizontal = 16.dp))
        bonded.forEach { d -> ListRow(d.name ?: d.address, subtitle = d.address, onClick = { onSet(d.address, d.name); open = false }); Rule() }
        if (address != null) ListRow(stringResource(R.string.settings_bt_turn_off), onClick = { onSet(null, null); open = false })
    }
}


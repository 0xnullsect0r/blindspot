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
    val g = (ctx.applicationContext as App).graph
    val s by g.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun set(f: (dev.nullsect0r.blindspot.data.AppSettings) -> dev.nullsect0r.blindspot.data.AppSettings) { scope.launch { g.settings.update(f) } }
    var icon by remember { mutableStateOf(AppIcon.chosen(ctx)) }
    var advanced by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }

    Screen("Settings", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Section("Appearance")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Label("Map style"); Spacer(Modifier.height(6.dp))
                Segmented(listOf(MapStyle.DARK to "Dark", MapStyle.NIGHT to "Night", MapStyle.SUNLIGHT to "Sunlight"), s.mapStyle, { v -> set { it.copy(mapStyle = v) } })
            }
            ToggleRow("Night style after dark", s.autoNight, { v -> set { it.copy(autoNight = v) } }, subtitle = "While navigating, 8 pm to 6 am")
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Label("Units"); Spacer(Modifier.height(6.dp))
                Segmented(listOf(Units.IMPERIAL to "Miles", Units.METRIC to "Kilometres"), s.units, { v -> set { it.copy(units = v) } })
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Label("App icon"); Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconChoice(AppIcon.DEFAULT, false, icon == AppIcon.DEFAULT, Modifier.weight(1f)) { AppIcon.request(ctx, it); icon = it }
                    IconChoice(AppIcon.LINE, true, icon == AppIcon.LINE, Modifier.weight(1f)) { AppIcon.request(ctx, it); icon = it }
                }
                Spacer(Modifier.height(6.dp))
                Text(if (icon != AppIcon.current(ctx)) "Your home screen switches to it when you leave Blindspot." else "Both icons support themed icons on Android 13+.", style = Type.small, color = Tokens.label)
            }

            Section("Alerts")
            ToggleRow("Camera alerts", s.alertsOn, { v -> set { it.copy(alertsOn = v) } }, icon = Icons.Outlined.NotificationsActive)
            ToggleRow("Spoken guidance and alerts", s.voiceOn, { v -> set { it.copy(voiceOn = v) } }, icon = Icons.Outlined.RecordVoiceOver)
            SliderRow("First alert", s.alertFarFt, 500..3000, 100, { Format.feet(it, s.units) }) { v -> set { it.copy(alertFarFt = v) } }
            SliderRow("Second alert", s.alertNearFt, 100..1000, 50, { Format.feet(it, s.units) }) { v -> set { it.copy(alertNearFt = v) } }
            SliderRow("Alert volume", (s.alertVolume * 100).toInt(), 10..100, 10, { "$it%" }) { v -> set { it.copy(alertVolume = v / 100f) } }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Label("Alert sound"); Spacer(Modifier.height(6.dp))
                Segmented(listOf("chime" to "Chime", "beep" to "Beep", "none" to "None"), s.alertSound, { v -> set { it.copy(alertSound = v) } })
            }
            QuietHours(s.quietStartMin, s.quietEndMin) { a, b -> set { it.copy(quietStartMin = a, quietEndMin = b) } }
            val brands = g.cameras.set.value.brands.take(8)
            if (brands.isNotEmpty()) {
                Text("Alert for these brands", style = Type.bodyStrong, color = Tokens.bone, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                brands.forEach { b -> ToggleRow(b, b !in s.mutedBrands, { on -> set { it.copy(mutedBrands = if (on) it.mutedBrands - b else it.mutedBrands + b) } }) }
            }
            ToggleRow("Show speed while driving", s.showSpeed, { v -> set { it.copy(showSpeed = v) } })

            Section("Drive")
            BluetoothPicker(s.btAutoStartAddress, s.btAutoStartName) { addr, name -> set { it.copy(btAutoStartAddress = addr, btAutoStartName = name) } }

            Section("Privacy")
            ToggleRow("Trip log", s.tripLogOn, { v -> set { it.copy(tripLogOn = v) } }, subtitle = "Encrypted on this phone, for Trips & exposure", icon = Icons.Outlined.Timeline)
            SliderRow("Keep trips for", s.tripRetentionDays, 7..365, 1, { "$it days" }) { v -> set { it.copy(tripRetentionDays = v) } }
            ListRow("Clear recent searches", icon = Icons.Outlined.History, onClick = { scope.launch { g.db.places().clearRecents() } })
            Text("Blindspot has no accounts, analytics, ads or crash reporting. Your location never leaves this phone: the only network use is downloading regions and camera updates from the pack server, and OpenStreetMap when you submit a camera.",
                style = Type.small, color = Tokens.paper, modifier = Modifier.padding(16.dp))

            Section("Camera data")
            SliderRow("Refresh cameras every", s.refreshHours, 1..24, 1, { "$it h" }) { v -> set { it.copy(refreshHours = v) } }
            ToggleRow("Refresh on mobile data", s.refreshOnMobile, { v -> set { it.copy(refreshOnMobile = v) } }, subtitle = "Updates are a few kilobytes")

            Section("Car display")
            ToggleRow("Car display", s.carDisplayOn, { v -> set { it.copy(carDisplayOn = v) } }, subtitle = "Show navigation on a tablet or head unit on the same Wi-Fi or your hotspot")
            if (s.carDisplayOn) {
                val code by dev.nullsect0r.blindspot.car.CarDisplay.code.collectAsStateWithLifecycle()
                val addr by dev.nullsect0r.blindspot.car.CarDisplay.address.collectAsStateWithLifecycle()
                val n by dev.nullsect0r.blindspot.car.CarDisplay.clients.collectAsStateWithLifecycle()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (addr == null) Text("Connect to Wi-Fi or turn on your hotspot to pair a display.", style = Type.small, color = Tokens.paper)
                    else {
                        Label("Open on the display"); Text("http://$addr:${dev.nullsect0r.blindspot.car.CarDisplay.PORT}", style = Type.num(16.sp), color = Tokens.bone)
                        Spacer(Modifier.height(8.dp)); Label("Pairing code"); Text(code, style = Type.num(28.sp), color = Tokens.bone)
                        Text(if (n == 0) "No display connected" else "$n display" + (if (n == 1) "" else "s") + " connected", style = Type.small, color = Tokens.label)
                        BsButton("New code", { dev.nullsect0r.blindspot.car.CarDisplay.code.value = dev.nullsect0r.blindspot.car.CarDisplay.newCode() }, kind = ButtonKind.GHOST)
                    }
                }
            }

            Section("About")
            ListRow("Blindspot ${BuildConfig.VERSION_NAME}", subtitle = if (BuildConfig.STORE == "play") "Google Play" else "GitHub", icon = Icons.Outlined.Info,
                onClick = { if (++taps >= 7) advanced = true })
            ListRow("Check for updates", icon = Icons.Outlined.SystemUpdate, onClick = { StoreUpdates.check(ctx, manual = true) })
            ListRow("Source code (AGPL-3.0)", icon = Icons.Outlined.Code, onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.REPO}"))) })
            ListRow("Website", icon = Icons.Outlined.Public, onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.SITE))) })
            ListRow("Third-party notices", icon = Icons.Outlined.Gavel, onClick = { go(Routes.LICENSES) })
            if (CrashLog.file(ctx).exists()) ListRow("Export crash log", subtitle = "Stays on your phone unless you share it", icon = Icons.Outlined.BugReport, onClick = {
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", CrashLog.file(ctx))
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Crash log"))
            })
            if (advanced || s.packServer != BuildConfig.PACK_SERVER) {
                Section("Advanced")
                var server by remember { mutableStateOf(s.packServer) }
                BsTextField(server, { server = it }, Modifier.padding(horizontal = 16.dp), label = "Pack server", onIme = { set { it.copy(packServer = server.trim()) } })
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BsButton("Save", { set { it.copy(packServer = server.trim()) } }, kind = ButtonKind.SECONDARY)
                    BsButton("Reset", { server = BuildConfig.PACK_SERVER; set { it.copy(packServer = BuildConfig.PACK_SERVER) } }, kind = ButtonKind.GHOST)
                }
                Text("For self-hosting. Packs must be signed with the key pinned in the app.", style = Type.small, color = Tokens.label, modifier = Modifier.padding(horizontal = 16.dp))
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
        Text(icon.label, style = Type.small, color = if (selected) Tokens.accentBright else Tokens.bone)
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
    ToggleRow("Quiet hours", on, { v -> if (v) onSet(22 * 60, 7 * 60) else onSet(0, 0) }, subtitle = if (on) "%02d:%02d – %02d:%02d · alerts are on screen and haptic only".format(start / 60, start % 60, end / 60, end % 60) else "Alerts make sound at any time")
    if (on) {
        SliderRow("Quiet from", start / 60, 0..23, 1, { "%02d:00".format(it) }) { h -> onSet(h * 60, end) }
        SliderRow("Quiet until", end / 60, 0..23, 1, { "%02d:00".format(it) }) { h -> onSet(start, h * 60) }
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
    ListRow("Start free drive with my car", subtitle = name?.let { "When $it connects" } ?: "Off: choose your car's Bluetooth", icon = Icons.Outlined.Bluetooth,
        onClick = { if (granted) open = !open else if (Build.VERSION.SDK_INT >= 31) perm.launch(android.Manifest.permission.BLUETOOTH_CONNECT) })
    if (open) {
        val bonded = runCatching { ctx.getSystemService(BluetoothManager::class.java).adapter?.bondedDevices?.toList() ?: emptyList() }.getOrDefault(emptyList())
        if (bonded.isEmpty()) Text("No paired devices.", style = Type.small, color = Tokens.label, modifier = Modifier.padding(horizontal = 16.dp))
        bonded.forEach { d -> ListRow(d.name ?: d.address, subtitle = d.address, onClick = { onSet(d.address, d.name); open = false }); Rule() }
        if (address != null) ListRow("Turn off", onClick = { onSet(null, null); open = false })
    }
}


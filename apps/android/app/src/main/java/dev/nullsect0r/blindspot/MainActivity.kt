package dev.nullsect0r.blindspot

import androidx.navigation.compose.currentBackStackEntryAsState
import kotlinx.coroutines.flow.first
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.gpx.Gpx
import dev.nullsect0r.blindspot.core.search.Coordinates
import dev.nullsect0r.blindspot.core.share.RouteLink
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.nav.NavService
import dev.nullsect0r.blindspot.osm.Osm
import dev.nullsect0r.blindspot.ui.Routes
import dev.nullsect0r.blindspot.ui.cameras.CamerasScreen
import dev.nullsect0r.blindspot.ui.home.HomeScreen
import dev.nullsect0r.blindspot.ui.home.HomeVm
import dev.nullsect0r.blindspot.ui.learn.LearnScreen
import dev.nullsect0r.blindspot.ui.nav.NavigateScreen
import dev.nullsect0r.blindspot.ui.onboarding.Onboarding
import dev.nullsect0r.blindspot.ui.osm.OsmEditScreen
import dev.nullsect0r.blindspot.ui.regions.RegionsScreen
import dev.nullsect0r.blindspot.ui.settings.LicensesScreen
import dev.nullsect0r.blindspot.ui.settings.SettingsScreen
import dev.nullsect0r.blindspot.ui.share.QrDialog
import dev.nullsect0r.blindspot.ui.theme.BlindspotTheme
import dev.nullsect0r.blindspot.ui.theme.StateView
import dev.nullsect0r.blindspot.ui.theme.Tokens
import dev.nullsect0r.blindspot.ui.trips.TripsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shown once on the launch after a crash (docs/spec/states.md); the log stays local, exportable from Settings. */
@Composable
internal fun CrashScreen(onContinue: () -> Unit) {
    StateView(androidx.compose.material.icons.Icons.Outlined.ErrorOutline, stringResource(R.string.crash_title),
        stringResource(R.string.crash_body),
        Modifier.fillMaxSize().background(Tokens.ink).statusBarsPadding(), action = stringResource(R.string.common_continue), onAction = onContinue)
}

class MainActivity : ComponentActivity() {
    private val vm: HomeVm by viewModels()
    private val routeTo = Channel<String>(Channel.CONFLATED)

    override fun onResume() {
        super.onResume()
        // Ghost Kit installed while Blindspot was running: start the link now (a no-op once started or without it).
        val g = (application as App).graph
        dev.nullsect0r.blindspot.ghostkit.GhostKitLink.start(this) { g.cameras.reload() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Tokens.ink.toArgb()), SystemBarStyle.dark(Tokens.ink.toArgb()))
        super.onCreate(savedInstanceState)
        val g = (application as App).graph
        val crashed = CrashLog.consumeCrashed(this)
        setContent {
            BlindspotTheme {
                val s by g.settings.state.collectAsStateWithLifecycle()
                var showCrash by remember { mutableStateOf(crashed) }
                val nav = rememberNavController()
                val mode by g.nav.mode.collectAsStateWithLifecycle()
                if (!s.onboarded) { Onboarding {}; return@BlindspotTheme }
                if (showCrash) {
                    CrashScreen { showCrash = false }
                    return@BlindspotTheme
                }
                NavHost(nav, Routes.HOME, Modifier.fillMaxSize().background(Tokens.ink)) {
                    composable(Routes.HOME) {
                        HomeScreen(vm, go = { nav.navigate(it) }, onNavigate = {
                            NavService.send(this@MainActivity, NavService.ACTION_NAVIGATE)
                            nav.navigate(Routes.NAVIGATE)
                        })
                    }
                    composable(Routes.NAVIGATE) { NavigateScreen(onExit = { nav.popBackStack(Routes.HOME, false) }) }
                    composable(Routes.REGIONS) { RegionsScreen { nav.popBackStack() } }
                    composable(Routes.CAMERAS) { CamerasScreen({ nav.popBackStack() }, { nav.navigate(it) }) }
                    composable(Routes.TRIPS) { TripsScreen { nav.popBackStack() } }
                    composable(Routes.LEARN) { LearnScreen { nav.popBackStack() } }
                    composable(Routes.SETTINGS) { SettingsScreen({ nav.popBackStack() }, { nav.navigate(it) }) }
                    composable(Routes.LICENSES) { LicensesScreen { nav.popBackStack() } }
                    composable(Routes.OSM_EDIT) { e -> OsmEditScreen(Uri.decode(e.arguments?.getString("id") ?: "")) { nav.popBackStack() } }
                }
                QrDialog()
                StoreUpdates.Host(visible = mode != Mode.NAVIGATING && mode != Mode.FREEDRIVE)
                // Only once the NavHost has set its graph (a cold start into free drive from the tile or a shortcut
                // used to navigate first and crash), and never from onboarding or the crash screen (no graph there).
                LaunchedEffect(nav) {
                    nav.currentBackStackEntryFlow.first()
                    for (r in routeTo) nav.navigate(r) { launchSingleTop = true }
                }
                val entry by nav.currentBackStackEntryAsState()
                LaunchedEffect(mode, entry != null) {
                    if (entry == null) return@LaunchedEffect
                    if ((mode == Mode.NAVIGATING || mode == Mode.FREEDRIVE) && nav.currentDestination?.route != Routes.NAVIGATE) nav.navigate(Routes.NAVIGATE) { launchSingleTop = true }
                }
            }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        i ?: return
        val g = (application as App).graph
        val data = i.data
        when {
            i.action == ACTION_OPEN_NAV -> routeTo.trySend(Routes.NAVIGATE)
            i.action == ACTION_CAMERAS -> routeTo.trySend(Routes.CAMERAS)
            i.action == ACTION_FREE_DRIVE -> { NavService.send(this, NavService.ACTION_FREE_DRIVE); routeTo.trySend(Routes.NAVIGATE) }
            i.action == ACTION_HOME || i.action == ACTION_WORK -> lifecycleScope.launch {
                val p = g.db.places().byKind(if (i.action == ACTION_HOME) PlaceKind.HOME else PlaceKind.WORK)
                if (p != null) vm.directionsTo(LatLon(p.lat, p.lon), p.name)
                else { val which = getString(if (i.action == ACTION_HOME) R.string.home_place_home else R.string.home_place_work); vm.toast(getString(R.string.home_place_unset_cd, which)) }
            }
            data?.scheme == "blindspot" && data.host == "osm-callback" -> lifecycleScope.launch(Dispatchers.IO) { runCatching { Osm.onRedirect(this@MainActivity, data) } }
            data != null && RouteLink.parse(data.toString()) != null -> {
                val l = RouteLink.parse(data.toString())!!
                lifecycleScope.launch {
                    if (l.rangeFt != null || l.directional != null) g.settings.update { it.copy(rangeFt = l.rangeFt ?: it.rangeFt, directional = l.directional ?: it.directional) }
                    vm.planStops(l.stops.mapIndexed { idx, p -> p to l.names.getOrNull(idx) }, l.option)
                }
            }
            data?.scheme == "geo" -> {
                val p = Coordinates.geo(data.toString())
                val q = geoQuery(data)
                if (p != null) vm.directionsTo(p, q?.substringAfter('(')?.substringBefore(')')?.takeIf { it.isNotBlank() } ?: getString(R.string.shared_place))
                else if (q != null) vm.onQuery(Uri.decode(q))
            }
            i.action == Intent.ACTION_VIEW && data != null -> importGpx(data)
            i.action == Intent.ACTION_SEND -> {
                val stream = androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
                if (stream != null) importGpx(stream)
                else i.getStringExtra(Intent.EXTRA_TEXT)?.let { t ->
                    // A shared geo: link, coordinates or address text.
                    Regex("""geo:[-\d.,]+""").find(t)?.value?.let { Coordinates.geo(it) }?.let { vm.directionsTo(it, t.lineSequence().first().take(60)); return }
                    RouteLink.parse(Regex("""\S*blindspot\S*""").find(t)?.value ?: "")?.let { handle(Intent(Intent.ACTION_VIEW, Uri.parse(Regex("""\S*blindspot\S*""").find(t)!!.value))); return }
                    vm.onQuery(t.lineSequence().first().take(120))
                }
            }
        }
    }

    private fun importGpx(uri: Uri) {
        lifecycleScope.launch {
            val stops = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openInputStream(uri)!!.use { Gpx.parse(it.readBytes().decodeToString()) } }.getOrNull()
            } ?: return@launch
            val pts = Gpx.stops(stops)
            if (pts.size >= 2) vm.planStops(pts.mapIndexed { idx, p -> p to if (idx == 0) getString(R.string.gpx_start) else if (idx == pts.lastIndex) (stops.name ?: getString(R.string.gpx_end)) else null })
        }
    }

    companion object {
        const val ACTION_OPEN_NAV = "dev.nullsect0r.blindspot.OPEN_NAV"
        const val ACTION_CAMERAS = "dev.nullsect0r.blindspot.OPEN_CAMERAS"
        const val ACTION_FREE_DRIVE = "dev.nullsect0r.blindspot.START_FREE_DRIVE"
        const val ACTION_HOME = "dev.nullsect0r.blindspot.GO_HOME"
        const val ACTION_WORK = "dev.nullsect0r.blindspot.GO_WORK"
    }
}

/** The `q=` of a `geo:` link ("geo:45.5,-122.6?q=45.5,-122.6(Label)"). geo: URIs are opaque, so Uri.getQueryParameter throws on them. */
internal fun geoQuery(uri: Uri): String? = uri.schemeSpecificPart?.substringAfter("q=", "")?.takeIf { it.isNotBlank() }

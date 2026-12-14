package dev.nullsect0r.blindspot

import android.app.Application
import dev.nullsect0r.blindspot.cameras.CameraRepo
import dev.nullsect0r.blindspot.cameras.WatchedAreas
import dev.nullsect0r.blindspot.cameras.toCamera
import dev.nullsect0r.blindspot.data.Db
import dev.nullsect0r.blindspot.data.Http
import dev.nullsect0r.blindspot.data.SettingsRepo
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine
import dev.nullsect0r.blindspot.nav.NavState
import dev.nullsect0r.blindspot.packs.DeltaWorker
import dev.nullsect0r.blindspot.packs.PackStore
import dev.nullsect0r.blindspot.routing.RoutingService
import dev.nullsect0r.blindspot.search.SearchRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The app's objects, built once (no DI framework: a handful of singletons). */
class Graph(val app: App) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepo(app, scope)
    val http = Http("Blindspot-Android/${BuildConfig.VERSION_NAME}")
    val packs = PackStore(app)
    val db: Db by lazy { Db.open(app) }
    val cameras by lazy { CameraRepo(app, packs, { db.cameras().userCamerasNow().map { it.toCamera() } }, scope) { dev.nullsect0r.blindspot.ghostkit.GhostKitLink.fixed.value } }
    val watched by lazy { WatchedAreas(app, db, cameras) }
    val routing = RoutingService(app, packs)
    val search = SearchRepo(packs)
    val nav = NavState()
    val lastRefresh = MutableStateFlow(0L)

    fun onPacksChanged() {
        routing.invalidate()
        search.close()
        cameras.reload()
    }

    fun start() {
        scope.launch {
            settings.state.map { it.zones() }.distinctUntilChanged().collect { cameras.setZones(it) }
        }
        scope.launch {
            settings.state.map { it.units }.distinctUntilChanged().collect {
                routing.units = if (it == Units.IMPERIAL) ValhallaEngine.Units.MILES else ValhallaEngine.Units.KILOMETERS
            }
        }
        scope.launch { settings.state.map { it.refreshHours to it.refreshOnMobile }.distinctUntilChanged().collect { (h, m) -> DeltaWorker.schedule(app, h, m) } }
        cameras.reload()
        // Ghost Kit's pins (fixed cameras into the merge, sightings for the map and soft avoidance); a no-op without it.
        dev.nullsect0r.blindspot.ghostkit.GhostKitLink.start(app) { cameras.reload() }
        scope.launch { dev.nullsect0r.blindspot.trips.TripLog.prune(this@Graph) }
        scope.launch {
            settings.state.map { it.carDisplayOn }.distinctUntilChanged().collect { on ->
                if (on) dev.nullsect0r.blindspot.car.CarDisplay.start(app) else dev.nullsect0r.blindspot.car.CarDisplay.stop()
            }
        }
    }
}

class App : Application(), NavkitHost {
    lateinit var graph: Graph

    // navkit's pack and camera-refresh workers (docs/spec/library.md).
    override val navkitPacks get() = graph.packs
    override val navkitHttp get() = graph.http
    override val navkitPackServer get() = graph.settings.now.packServer
    override val navkitNotificationIcon get() = R.drawable.ic_notification
    override fun onPacksChanged() = graph.onPacksChanged()
    override suspend fun onCameraDeltasFetched(changed: Boolean) {
        if (changed) graph.cameras.reload()
        graph.watched.check()
        graph.lastRefresh.value = System.currentTimeMillis()
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        graph = Graph(this)
        graph.start()
        if (graph.packs.installed.value.isNotEmpty()) DeltaWorker.runNow(this)
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = AppIcon.applyPending(this@App)
        })
    }
}

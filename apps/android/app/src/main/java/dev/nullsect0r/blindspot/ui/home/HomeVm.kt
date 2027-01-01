package dev.nullsect0r.blindspot.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.avoid.NoRouteException
import dev.nullsect0r.blindspot.core.avoid.NoRouteReason
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.PlanStage
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.data.Place
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.search.ResultKind
import dev.nullsect0r.blindspot.search.SearchResult
import dev.nullsect0r.blindspot.ui.map.MapMove
import dev.nullsect0r.blindspot.ui.map.Viewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A stop in the plan: where, and what to call it. */
data class Stop(val pos: LatLon?, val name: String = "")

enum class Sheet { MIN, PEEK, FULL }

sealed interface PlanUi {
    data object Idle : PlanUi
    /** [draft]: the fastest line, shown while cameras are still being avoided. */
    data class Working(val stage: PlanStage, val draft: List<LatLon>? = null) : PlanUi
    data class Ready(val plan: Plan, val selected: OptionKind) : PlanUi
    data class Failed(val message: String, val reason: NoRouteReason?) : PlanUi
}

/** UI events: navigation and one-shot effects go through a Channel (PLAN §8 Compose rules). */
sealed interface HomeEvent {
    data object StartNavigation : HomeEvent
    data class Toast(val text: String) : HomeEvent
    data object Haptic : HomeEvent
}

class HomeVm(app: Application) : AndroidViewModel(app) {
    val g = (app as App).graph

    private val box = SearchBox(viewModelScope, Dispatchers.IO) { q ->
        // Around what's on screen, like Google Maps; your position before the map has moved.
        g.search.search(q, viewport.value?.center ?: g.nav.fix.value?.pos, 30, searchRoute())
    }
    val query = box.query
    val results = box.results
    val searching = box.searching
    val sheet = MutableStateFlow(Sheet.PEEK)
    val move = MutableStateFlow<MapMove?>(null)
    val viewport = MutableStateFlow<Viewport?>(null)
    val pin = MutableStateFlow<SearchResult?>(null)
    val selectedCamera = MutableStateFlow<Camera?>(null)

    /** Planning: start, vias, destination. Empty means not planning. */
    val stops = MutableStateFlow<List<Stop>>(emptyList())
    val planUi = MutableStateFlow<PlanUi>(PlanUi.Idle)
    /** Index of the stop being picked on the map ("Tap to set"); null when not picking. */
    val picking = MutableStateFlow<Int?>(null)
    /** Custom route editing: undo history of via lists (max 20). */
    private val undo = ArrayDeque<List<Stop>>()
    val canUndo = MutableStateFlow(false)
    /** Mark a camera here: position and direction (null = unknown). */
    val marking = MutableStateFlow<Pair<LatLon, Double?>?>(null)

    private val events = Channel<HomeEvent>(Channel.BUFFERED)
    fun toast(text: String) { events.trySend(HomeEvent.Toast(text)) }
    val eventFlow = events.receiveAsFlow()

    private fun str(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    private var planJob: Job? = null

    private val prefs = app.getSharedPreferences("search", android.content.Context.MODE_PRIVATE)
    /** What was searched lately (newest first), offered under the search box. */
    val recentQueries = MutableStateFlow(prefs.getString("recent", "")!!.split('\n').filter { it.isNotBlank() })
    /** Search along the planned route instead of around the map. */
    val alongRoute = MutableStateFlow(false)

    private fun rememberQuery(q: String) {
        val t = q.trim().takeIf { it.length >= 2 } ?: return
        val l = (listOf(t) + recentQueries.value.filter { !it.equals(t, ignoreCase = true) }).take(6)
        recentQueries.value = l
        prefs.edit().putString("recent", l.joinToString("\n")).apply()
    }

    fun clearRecentQueries() { recentQueries.value = emptyList(); prefs.edit().remove("recent").apply() }

    /** The route to search along, when "Along route" is on and a route is planned. */
    fun searchRoute(): List<LatLon>? = if (alongRoute.value) (planUi.value as? PlanUi.Ready)?.let { it.plan.option(it.selected)?.route?.points } else null

    fun onQuery(q: String) = box.onQuery(q)

    /** A category chip: searches it as if typed, and remembers it. */
    fun searchFor(q: String) { onQuery(q); rememberQuery(q) }

    fun setAlongRoute(on: Boolean) { alongRoute.value = on; if (query.value.isNotBlank()) onQuery(query.value) }

    fun choose(r: SearchResult) {
        rememberQuery(query.value)
        box.clear()
        viewModelScope.launch { addRecent(r.name, r.detail, r.pos) }
        val pickingIdx = picking.value
        if (stops.value.isNotEmpty()) {
            val idx = pickingIdx ?: stops.value.indexOfFirst { it.pos == null }.takeIf { it >= 0 } ?: stops.value.lastIndex
            setStop(idx, Stop(r.pos, r.name))
            picking.value = null
        } else {
            pin.value = r
            move.value = MapMove.To(r.pos, r.zoom)
            sheet.value = Sheet.PEEK
        }
    }

    /** Directions straight from a result row. Along the route, the place becomes a stop on the way. */
    fun directionsToResult(r: SearchResult) {
        rememberQuery(query.value)
        box.clear()
        viewModelScope.launch { addRecent(r.name, r.detail, r.pos) }
        if (searchRoute() != null) { alongRoute.value = false; addVia(r.pos, r.name) } else directionsTo(r.pos, r.name)
    }

    private suspend fun addRecent(name: String, detail: String?, p: LatLon) = runCatching {
        val dao = g.db.places()
        dao.deleteRecentAt(p.lat, p.lon)
        dao.upsert(Place(kind = PlaceKind.RECENT, name = name, detail = detail, lat = p.lat, lon = p.lon))
        dao.trimRecents()
    }

    /** "Directions" from a pin or a place: start at my location (if known), go there. */
    fun directionsTo(p: LatLon, name: String) {
        val me = g.nav.fix.value?.pos
        pin.value = null
        stops.value = listOf(Stop(me, if (me != null) str(R.string.home_my_location) else ""), Stop(p, name))
        if (me == null) picking.value = 0
        replan()
    }

    /**
     * A navigation request (Assistant's "navigate to …", a google.navigation: or geo: link): a place name is searched
     * offline and its best match taken; then the route is planned around cameras and guidance starts once it's
     * ready. No position yet: the plan waits for a start, as Directions does. Nothing found: the search box shows it.
     */
    fun navigateTo(t: dev.nullsect0r.blindspot.car.auto.CarIntents.Target) {
        viewModelScope.launch {
            val (pos, name) = when (t) {
                is dev.nullsect0r.blindspot.car.auto.CarIntents.At -> t.pos to (t.label ?: str(R.string.shared_place))
                is dev.nullsect0r.blindspot.car.auto.CarIntents.Find -> {
                    val near = g.nav.fix.value?.pos ?: viewport.value?.center
                    val hit = withContext(Dispatchers.IO) { runCatching { g.search.search(t.query, near, 1).firstOrNull() }.getOrNull() }
                        ?: run { onQuery(t.query); return@launch }
                    hit.pos to hit.name
                }
            }
            directionsTo(pos, name)
            if (g.nav.fix.value == null) return@launch
            planUi.value = PlanUi.Working(PlanStage.FindingFastest)
            val done = kotlinx.coroutines.withTimeoutOrNull(180_000) { planUi.first { it is PlanUi.Ready || it is PlanUi.Failed } }
            if (done is PlanUi.Ready) start()
        }
    }

    fun startPlanning() {
        val me = g.nav.fix.value?.pos
        stops.value = listOf(Stop(me, if (me != null) str(R.string.home_my_location) else ""), Stop(null))
        picking.value = null
        sheet.value = Sheet.FULL
    }

    fun setStop(i: Int, s: Stop) {
        pushUndo()
        stops.value = stops.value.toMutableList().also { if (i in it.indices) it[i] = s else it += s }
        replan()
    }

    fun useMyLocation(i: Int) {
        val me = g.nav.fix.value?.pos ?: run { events.trySend(HomeEvent.Toast(str(R.string.home_waiting_gps))); return }
        setStop(i, Stop(me, str(R.string.home_my_location)))
    }

    fun swap() {
        if (stops.value.size < 2) return
        pushUndo()
        stops.value = stops.value.reversed()
        replan()
    }

    fun addVia(p: LatLon? = null, name: String = "") {
        if (stops.value.size >= 11) { events.trySend(HomeEvent.Toast(str(R.string.plan_max_stops))); return }
        pushUndo()
        val s = stops.value.toMutableList()
        // A via dropped on the map goes into the leg it is nearest to.
        val at = if (p == null || s.any { it.pos == null }) s.lastIndex else bestInsert(s.map { it.pos!! }, p)
        s.add(at, Stop(p, name.ifBlank { if (p != null) str(R.string.plan_via) else "" }))
        stops.value = s
        events.trySend(HomeEvent.Haptic)
        if (p == null) picking.value = at else replan()
    }

    private fun bestInsert(pts: List<LatLon>, p: LatLon): Int {
        var best = 1; var bestCost = Double.MAX_VALUE
        for (i in 1 until pts.size) {
            val cost = dev.nullsect0r.blindspot.core.geo.Geo.distance(pts[i - 1], p) + dev.nullsect0r.blindspot.core.geo.Geo.distance(p, pts[i]) - dev.nullsect0r.blindspot.core.geo.Geo.distance(pts[i - 1], pts[i])
            if (cost < bestCost) { bestCost = cost; best = i }
        }
        return best
    }

    fun removeStop(i: Int) {
        val s = stops.value
        if (s.size <= 2) { if (i == s.lastIndex) setStop(i, Stop(null)) else setStop(i, Stop(null)); return }
        pushUndo()
        stops.value = s.toMutableList().also { it.removeAt(i) }
        events.trySend(HomeEvent.Haptic)
        replan()
    }

    fun moveStop(from: Int, to: Int) {
        val s = stops.value.toMutableList()
        if (from !in s.indices || to !in s.indices) return
        pushUndo()
        s.add(to, s.removeAt(from))
        stops.value = s
        replan()
    }

    fun clearVias() {
        if (stops.value.size <= 2) return
        pushUndo()
        stops.value = listOf(stops.value.first(), stops.value.last())
        replan()
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        stops.value = prev
        canUndo.value = undo.isNotEmpty()
        replan()
    }

    private fun pushUndo() {
        undo.addLast(stops.value)
        while (undo.size > 20) undo.removeFirst()
        canUndo.value = true
    }

    fun optimiseOrder() {
        val s = stops.value
        if (s.size <= 3 || s.any { it.pos == null }) return
        viewModelScope.launch {
            runCatching {
                val order = g.routing.optimiseOrder(s.map { it.pos!! }, g.cameras.loadedIndex())
                pushUndo()
                stops.value = order.map { p -> s.first { it.pos == p } }
                replan()
            }.onFailure { events.trySend(HomeEvent.Toast(it.message ?: str(R.string.plan_optimise_failed))) }
        }
    }

    fun cancelPlanning() {
        planJob?.cancel()
        stops.value = emptyList(); planUi.value = PlanUi.Idle; picking.value = null
        undo.clear(); canUndo.value = false
        g.nav.plan.value = null; g.nav.option.value = null; g.nav.stops.value = emptyList()
        if (g.nav.mode.value == Mode.PREVIEW) g.nav.mode.value = Mode.IDLE
        sheet.value = Sheet.PEEK
    }

    /** Stops a plan in progress; the stops stay to edit or plan again. */
    fun stopPlanning() {
        planJob?.cancel()
        planUi.value = PlanUi.Idle
    }

    /** Re-plan 300 ms after the last edit (FlockHopper's custom-route debounce). */
    fun replan(debounceMs: Long = 300) {
        planJob?.cancel()
        val s = stops.value
        if (s.size < 2 || s.any { it.pos == null }) { planUi.value = PlanUi.Idle; return }
        planJob = viewModelScope.launch {
            delay(debounceMs)
            planUi.value = PlanUi.Working(PlanStage.FindingFastest)
            try {
                val settings = g.settings.now
                var draft: List<LatLon>? = null
                val plan = g.routing.plan(s.map { it.pos!! }, g.cameras.loadedIndex(), settings.plan()) { st ->
                    if (st is PlanStage.Draft) draft = st.points
                    planUi.value = PlanUi.Working(st, draft)
                }
                    .let { dev.nullsect0r.blindspot.ghostkit.GhostKitLink.preferAround(it, dev.nullsect0r.blindspot.ghostkit.GhostKitLink.sightings.value) }
                planUi.value = PlanUi.Ready(plan, plan.selected)
                g.nav.plan.value = plan
                g.nav.option.value = plan.chosen
                g.nav.stops.value = s.map { it.pos!! }
                g.nav.destName.value = s.last().name.takeIf { it.isNotBlank() }
                g.nav.mode.value = Mode.PREVIEW
                fitRoute(plan)
                events.trySend(HomeEvent.Haptic)
            } catch (e: NoRouteException) {
                planUi.value = PlanUi.Failed(
                    when {
                        e.reason == NoRouteReason.NO_ROAD -> str(R.string.plan_no_road)
                        e.reason == NoRouteReason.ENGINE -> str(R.string.plan_engine_failed, e.code ?: 0)
                        e.code != null -> str(R.string.plan_outside_regions) // MISSING_PACK from the engine
                        else -> e.message ?: str(R.string.plan_no_route) // the app's own, already translated
                    },
                    e.reason,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                planUi.value = PlanUi.Failed(str(R.string.plan_routing_failed, e.message ?: e.javaClass.simpleName), NoRouteReason.ENGINE)
            }
        }
    }

    fun select(kind: OptionKind) {
        val r = planUi.value as? PlanUi.Ready ?: return
        val opt = r.plan.option(kind) ?: return
        planUi.value = r.copy(selected = kind)
        g.nav.option.value = opt
        events.trySend(HomeEvent.Haptic)
    }

    private fun fitRoute(plan: Plan) {
        val pts = plan.options.flatMap { it.route.points }
        if (pts.isNotEmpty()) move.value = MapMove.Fit(BBox.of(pts))
    }

    fun start() {
        if (planUi.value !is PlanUi.Ready) return
        events.trySend(HomeEvent.StartNavigation)
    }

    /** Map tap: sets the stop being picked, else drops a pin with the offline address. */
    fun onMapTap(p: LatLon) {
        val i = picking.value
        if (marking.value != null) { marking.value = p to marking.value?.second; return }
        if (i != null) {
            viewModelScope.launch {
                val name = withContext(Dispatchers.IO) { g.search.reverse(p) }
                picking.value = null
                setStop(i, Stop(p, name))
            }
            return
        }
        if (stops.value.isNotEmpty() && planUi.value is PlanUi.Ready) return
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { g.search.reverse(p) }
            pin.value = SearchResult(name, str(R.string.pin_dropped), p, ResultKind.COORDINATE)
        }
    }

    fun onLongPress(p: LatLon) {
        // While editing a route: a long press adds a via there (custom route).
        if (stops.value.size >= 2 && stops.value.all { it.pos != null }) { addVia(p); return }
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { g.search.reverse(p) }
            pin.value = SearchResult(name, str(R.string.pin_dropped), p, ResultKind.COORDINATE)
            events.trySend(HomeEvent.Haptic)
        }
    }

    fun beginMark(p: LatLon) { pin.value = null; marking.value = p to null; sheet.value = Sheet.PEEK }

    fun saveMark(direction: Double?, brand: String?) {
        val (p, _) = marking.value ?: return
        marking.value = null
        viewModelScope.launch {
            g.db.cameras().upsertUser(dev.nullsect0r.blindspot.data.UserCamera(
                id = "user:" + java.util.UUID.randomUUID().toString(), lat = p.lat, lon = p.lon,
                directions = direction?.let { "%.0f".format(it) } ?: "", brand = brand?.takeIf { it.isNotBlank() },
            ))
            g.cameras.reload()
            events.trySend(HomeEvent.Toast(str(R.string.plan_camera_marked)))
            events.trySend(HomeEvent.Haptic)
        }
    }

    fun savePlace(kind: PlaceKind, name: String, p: LatLon, detail: String? = null) {
        viewModelScope.launch {
            val dao = g.db.places()
            val existing = if (kind == PlaceKind.HOME || kind == PlaceKind.WORK) dao.byKind(kind) else null
            dao.upsert(Place(id = existing?.id ?: 0, kind = kind, name = name, detail = detail, lat = p.lat, lon = p.lon))
            events.trySend(HomeEvent.Toast(str(when (kind) { PlaceKind.HOME -> R.string.home_saved_as_home; PlaceKind.WORK -> R.string.home_saved_as_work; else -> R.string.home_saved_toast })))
        }
    }

    /** Plan from a link, GPX or shortcut. */
    fun planStops(list: List<Pair<LatLon, String?>>, option: OptionKind? = null) {
        stops.value = list.map { Stop(it.first, it.second ?: "") }
        sheet.value = Sheet.FULL
        replan(0)
        if (option != null) viewModelScope.launch {
            while (planUi.value is PlanUi.Working || planUi.value is PlanUi.Idle) delay(100)
            select(option)
        }
    }
}

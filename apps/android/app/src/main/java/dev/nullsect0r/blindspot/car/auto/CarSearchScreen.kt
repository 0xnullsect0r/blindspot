package dev.nullsect0r.blindspot.car.auto

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Work
import androidx.lifecycle.lifecycleScope
import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.data.Place
import dev.nullsect0r.blindspot.data.PlaceKind
import dev.nullsect0r.blindspot.search.SearchResult
import dev.nullsect0r.blindspot.ui.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Search from the car. Android Auto's search screen gives dictation (the car's microphone) at any time and the
 * keyboard while parked (Android Auto decides); the search itself is Blindspot's, offline, on the phone. Before
 * typing it lists saved places and recent searches. Picking a result shows the route options on the map.
 */
class CarSearchScreen(car: CarContext, private val g: Graph, private val main: CarNavScreen) : Screen(car) {
    private var query = ""
    private var results: List<SearchResult>? = null
    private var places: List<Place> = emptyList()
    private var job: Job? = null

    init {
        lifecycleScope.launch {
            val saved = g.db.places().saved().first()
            val recent = g.db.places().recents().first()
            places = (saved.sortedBy { it.kind.ordinal } + recent).distinctBy { "%.4f,%.4f".format(it.lat, it.lon) }.take(12)
            invalidate()
        }
    }

    private fun run(q: String, debounce: Long) {
        query = q
        job?.cancel()
        if (q.isBlank()) { results = null; invalidate(); return }
        job = lifecycleScope.launch {
            delay(debounce)
            val near = g.nav.fix.value?.pos
            results = withContext(Dispatchers.IO) { runCatching { g.search.search(q, near, 12) }.getOrDefault(emptyList()) }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val units = g.settings.state.value.units
        val items = ItemList.Builder()
        val r = results
        if (r == null) {
            items.setNoItemsMessage(carContext.getString(R.string.car_search_empty))
            places.forEach { p ->
                val title = when (p.kind) { PlaceKind.HOME -> carContext.getString(R.string.home_place_home); PlaceKind.WORK -> carContext.getString(R.string.home_place_work); else -> p.name }
                val icon = when (p.kind) { PlaceKind.HOME -> Icons.Outlined.Home; PlaceKind.WORK -> Icons.Outlined.Work; PlaceKind.RECENT -> Icons.Outlined.History; else -> Icons.Outlined.Place }
                items.addItem(Row.Builder().setTitle(title)
                    .apply { (if (p.kind == PlaceKind.HOME || p.kind == PlaceKind.WORK) p.name else p.detail)?.takeIf { it.isNotBlank() }?.let { addText(it) } }
                    .setImage(CarManeuvers.icon(icon))
                    .setOnClickListener { pick(LatLon(p.lat, p.lon), title, p.detail) }.build())
            }
        } else {
            items.setNoItemsMessage(carContext.getString(R.string.car_search_none, query))
            r.forEach { s ->
                val sub = listOfNotNull(s.detail, s.distanceM?.let { Format.distance(it, units) }).joinToString(" · ")
                items.addItem(Row.Builder().setTitle(s.name).apply { if (sub.isNotBlank()) addText(sub) }
                    .setImage(CarManeuvers.icon(Icons.Outlined.Place))
                    .setOnClickListener { pick(s.pos, s.name, s.detail) }.build())
            }
        }
        return SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) = run(searchText, 350)
            override fun onSearchSubmitted(searchText: String) = run(searchText, 0)
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint(carContext.getString(R.string.car_search_hint))
            .setInitialSearchText(query)
            .setShowKeyboardByDefault(false)
            .setLoading(job?.isActive == true && results == null)
            .apply { if (!(job?.isActive == true && results == null)) setItemList(items.build()) }
            .build()
    }

    private fun pick(pos: LatLon, name: String, detail: String?) {
        // Remembered as a recent search, as on the phone.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { g.db.places().upsert(Place(kind = PlaceKind.RECENT, name = name, detail = detail, lat = pos.lat, lon = pos.lon)) }
        }
        screenManager.pop()
        main.planTo(pos, name, start = false)
    }
}


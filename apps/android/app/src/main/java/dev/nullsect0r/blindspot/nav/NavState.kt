package dev.nullsect0r.blindspot.nav

import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.nav.CameraAlert
import dev.nullsect0r.blindspot.core.nav.Fix
import dev.nullsect0r.blindspot.core.nav.NavProgress
import kotlinx.coroutines.flow.MutableStateFlow

enum class Mode { IDLE, PREVIEW, NAVIGATING, FREEDRIVE, ARRIVED }

/** Shared live state: the nav service writes it; the UI and the car display read it. */
class NavState {
    val mode = MutableStateFlow(Mode.IDLE)
    val plan = MutableStateFlow<Plan?>(null)
    val option = MutableStateFlow<RouteOption?>(null)
    val stops = MutableStateFlow<List<LatLon>>(emptyList())
    /** The destination's name, for the trip log and the car display. */
    val destName = MutableStateFlow<String?>(null)
    val progress = MutableStateFlow<NavProgress?>(null)
    val fix = MutableStateFlow<Fix?>(null)
    val alert = MutableStateFlow<CameraAlert?>(null)
    val rerouting = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val gpsWaiting = MutableStateFlow(false)
    val satellites = MutableStateFlow(0)
    val noTts = MutableStateFlow(false)
}

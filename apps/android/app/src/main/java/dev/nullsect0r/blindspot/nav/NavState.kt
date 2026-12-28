package dev.nullsect0r.blindspot.nav

import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.nav.CameraAlert
import dev.nullsect0r.blindspot.core.nav.Fix
import dev.nullsect0r.blindspot.core.nav.NavProgress
import dev.nullsect0r.blindspot.core.nav.PinAlert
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
    /** A Ghost Kit sighting on the route ahead (docs/spec/navigation.md), shown on the phone and the car. */
    val pinAlert = MutableStateFlow<PinAlert?>(null)
    /** The shown pin's live distance ahead on the current route (re-placed after a re-route). */
    val pinAheadM = MutableStateFlow<Double?>(null)
    val rerouting = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val gpsWaiting = MutableStateFlow(false)
    val satellites = MutableStateFlow(0)
    val noTts = MutableStateFlow(false)
}

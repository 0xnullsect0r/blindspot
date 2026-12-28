package dev.nullsect0r.blindspot.core.nav

import dev.nullsect0r.blindspot.core.geo.LatLon

/**
 * The per-fix state around [PinAlerter] while navigating: the route's pin hits (recomputed only when the route or the
 * pins change, by identity), the alert to fire, and the alert currently shown with its live distance.
 *
 * Distances along the route are only comparable on the same route, so after a re-route the shown alert is re-placed on
 * the new route (the new hit for the same pin) or dropped if the new route no longer passes the pin.
 */
class PinAlertTracker(val alerter: PinAlerter = PinAlerter()) {
    /** The result of one fix: [fired] is new this fix (alert the driver); [shown] is still on screen, [aheadM] to go. */
    data class Update(val fired: PinAlert?, val shown: PinAlert?, val aheadM: Double?)

    private var routeKey: Any? = null
    private var pinsKey: Any? = null
    private var hits: List<PinHit> = emptyList()
    /** How many times the hits were computed (for tests). */
    var hitsComputed = 0
        private set

    /** The alert on screen, the instance [PinAlerter] fired (its [PinAlert.alongM] is on the route it fired on). */
    var shown: PinAlert? = null
        private set
    /** Where the shown pin is on the current route. */
    private var shownAlongM = 0.0

    /**
     * One fix on [route] (any identity, e.g. the route object; [points] its line) at [alongM] from its start. [pins]
     * is called only when [route] or [pinsKey] changed. Off route nothing fires (the distance along is unreliable).
     */
    fun onFix(
        route: Any,
        points: List<LatLon>,
        pinsKey: Any?,
        pins: () -> List<Pin>,
        alongM: Double,
        speedMps: Double?,
        offRoute: Boolean,
        nowMs: Long,
    ): Update {
        if (route !== routeKey || pinsKey !== this.pinsKey) {
            val rerouted = routeKey != null && route !== routeKey
            hits = PinAlerter.hits(points, pins())
            hitsComputed++
            routeKey = route; this.pinsKey = pinsKey
            if (rerouted) shown?.let { s ->
                val h = hits.firstOrNull { it.pin.id == s.pin.id }
                if (h == null) shown = null else shownAlongM = h.alongM
            }
        }
        val fired = if (offRoute) null else alerter.onRoute(hits, alongM, speedMps, nowMs)
        if (fired != null) { shown = fired; shownAlongM = fired.alongM }
        if (shown != null && alongM > shownAlongM) shown = null // passed it
        return Update(fired, shown, shown?.let { shownAlongM - alongM })
    }

    /** The shown alert timed out: hide it if it's still [a]. */
    fun dismiss(a: PinAlert) { if (shown === a) shown = null }

    /** A new trip: every pin may alert again; the hits are recomputed on the next fix. */
    fun reset() {
        alerter.reset(); shown = null; routeKey = null; pinsKey = null; hits = emptyList()
    }
}

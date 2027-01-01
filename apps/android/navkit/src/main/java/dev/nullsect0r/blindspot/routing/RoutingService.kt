package dev.nullsect0r.blindspot.routing

import dev.nullsect0r.blindspot.navkit.R
import android.content.Context
import dev.nullsect0r.blindspot.core.avoid.AvoidancePlanner
import dev.nullsect0r.blindspot.core.avoid.NoRouteException
import dev.nullsect0r.blindspot.core.avoid.NoRouteReason
import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.PlanSettings
import dev.nullsect0r.blindspot.core.avoid.PlanStage
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine
import dev.nullsect0r.blindspot.engine.OnDeviceValhalla
import dev.nullsect0r.blindspot.packs.PackStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the on-device Valhalla (rebuilt when packs change) and runs the avoidance planner off the
 * main thread. Everything happens on the phone.
 */
class RoutingService(private val ctx: Context, private val packs: PackStore) {
    private var valhalla: OnDeviceValhalla? = null
    private val lock = Mutex()
    var units = ValhallaEngine.Units.MILES

    fun invalidate() {
        synchronized(this) { valhalla?.close(); valhalla = null }
    }

    private fun engine(): ValhallaEngine = synchronized(this) {
        if (packs.installed.value.isEmpty()) throw NoRouteException(NoRouteReason.MISSING_PACK, ctx.getString(R.string.routing_need_region))
        val v = valhalla ?: OnDeviceValhalla(ctx, packs.tilesDir).also { valhalla = it }
        v.engine().also { it.units = units }
    }

    /** Checks every stop is inside an installed pack; names the missing region otherwise. */
    fun missingRegionFor(stops: List<LatLon>): String? {
        for (s in stops) if (packs.installedAt(s) == null) return packs.regionAt(s)?.name ?: ctx.getString(R.string.routing_this_area)
        return null
    }

    suspend fun plan(stops: List<LatLon>, index: CameraIndex, settings: PlanSettings, headingDeg: Double? = null, progress: (PlanStage) -> Unit = {}): Plan =
        withContext(Dispatchers.Default) {
            lock.withLock {
                missingRegionFor(stops)?.let { throw NoRouteException(NoRouteReason.MISSING_PACK, ctx.getString(R.string.routing_need_region_named, it)) }
                // Stops between engine calls once the caller's coroutine is cancelled (a new plan replaces this one,
                // or the user cancels), instead of holding the engine for the rest of a long plan.
                val job = coroutineContext[Job]
                AvoidancePlanner(engine(), index, settings) { job?.ensureActive() }.plan(stops, headingDeg, progress)
            }
        }

    suspend fun optimiseOrder(stops: List<LatLon>, index: CameraIndex): List<LatLon> = withContext(Dispatchers.Default) {
        lock.withLock { AvoidancePlanner(engine(), index).optimiseOrder(stops) }
    }
}

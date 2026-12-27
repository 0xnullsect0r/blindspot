package dev.nullsect0r.blindspot.ghostkit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.feed.CameraFeed
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.LocalFrame
import dev.nullsect0r.blindspot.core.geo.Planar
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.nav.Pin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A Ghost Kit sighting (a mobile pin: a patrol car, a drone, a tracker) for the map and soft avoidance. */
data class Sighting(val id: String, val pos: LatLon, val category: String, val radiusM: Double, val expiresAt: Long?, val lastSeen: Long? = null) {
    /** For the in-car alerts of sightings on the route ahead. */
    fun toPin() = Pin(id, pos, category, radiusM, lastSeen, expiresAt)
}

/** A live Ghost Kit alert, shown on the navigation screen and in Android Auto. */
data class GhostAlert(val category: String, val vendor: String, val device: String, val confidence: Double, val reason: String, val timeMs: Long)

/**
 * The link to Ghost Kit (github.com/0xnullsect0r/ghost-kit, docs/spec/app-link.md): all on the phone, no network.
 * Ghost Kit guards it with a signature permission, so it only works when both apps are signed with the same key.
 * When Ghost Kit isn't installed or the permission isn't granted, every call here is a silent no-op.
 */
object GhostKitLink {
    const val PACKAGE = "dev.nullsect0r.ghostkit"
    const val PERMISSION = "dev.nullsect0r.ghostkit.permission.LINK"
    private val AUTHORITY_URI: Uri = Uri.parse("content://dev.nullsect0r.ghostkit.pins")
    private val PINS_URI: Uri = Uri.parse("content://dev.nullsect0r.ghostkit.pins/pins")
    private const val ACTION_ALERT = "dev.nullsect0r.ghostkit.ALERT"
    private const val NAV_STARTED = "dev.nullsect0r.blindspot.NAV_STARTED"
    private const val NAV_STOPPED = "dev.nullsect0r.blindspot.NAV_STOPPED"
    /** How long an alert stays on screen. */
    const val ALERT_SHOW_MS = 20_000L

    private val _fixed = MutableStateFlow<List<Camera>>(emptyList())
    /** Ghost Kit's fixed pins (cameras it confirmed), for the camera merge (OSM wins on duplicates). */
    val fixed: StateFlow<List<Camera>> = _fixed
    private val _sightings = MutableStateFlow<List<Sighting>>(emptyList())
    val sightings: StateFlow<List<Sighting>> = _sightings
    private val _alert = MutableStateFlow<GhostAlert?>(null)
    val alert: StateFlow<GhostAlert?> = _alert

    private var observer: ContentObserver? = null
    private var alertReceiver: BroadcastReceiver? = null
    private val main = Handler(Looper.getMainLooper())

    fun available(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, PERMISSION) == PackageManager.PERMISSION_GRANTED &&
            runCatching { ctx.packageManager.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false)

    /** Reads the pins now and whenever Ghost Kit changes them. [onFixedChanged] reloads the camera set. */
    fun start(ctx: Context, onFixedChanged: () -> Unit) {
        if (observer != null || !available(ctx)) return
        val app = ctx.applicationContext
        val o = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) { if (read(app)) onFixedChanged() }
        }
        runCatching { app.contentResolver.registerContentObserver(PINS_URI, false, o); observer = o }
        if (read(app)) onFixedChanged()
    }

    /** True when the fixed pins changed. */
    private fun read(ctx: Context): Boolean {
        val text = runCatching { ctx.contentResolver.call(AUTHORITY_URI, "pins", null, null)?.getString("geojson") }.getOrNull() ?: return false
        val (fixed, mobile) = parse(text, System.currentTimeMillis())
        _sightings.value = mobile
        if (fixed == _fixed.value) return false
        _fixed.value = fixed
        return true
    }

    /** The pin feed split into fixed cameras (confidence 0.8, source ghostkit) and live sightings. */
    fun parse(text: String, nowMs: Long): Pair<List<Camera>, List<Sighting>> {
        val cams = runCatching { CameraFeed.parse(text).cameras }.getOrDefault(emptyList())
        val props = runCatching {
            Json.parseToJsonElement(text).jsonObject["features"]!!.jsonArray.mapNotNull { f -> f.jsonObject["properties"]?.jsonObject }
        }.getOrDefault(emptyList()).associateBy { it["id"]?.jsonPrimitive?.content }
        val fixed = ArrayList<Camera>(); val mobile = ArrayList<Sighting>()
        for (c in cams) {
            val p = props[c.id] ?: continue
            val expires = p["expires_at"]?.jsonPrimitive?.longOrNull
            if (expires != null && expires <= nowMs) continue
            if (p["kind"]?.jsonPrimitive?.content == "mobile") {
                mobile += Sighting(c.id, c.pos, p["category"]?.jsonPrimitive?.content ?: "other", p["radius_m"]?.jsonPrimitive?.doubleOrNull ?: 100.0, expires,
                    p["last_seen"]?.jsonPrimitive?.longOrNull)
            } else fixed += c.copy(confidence = 0.8)
        }
        return fixed to mobile
    }

    /** Navigation started: Ghost Kit goes to Drive; its alerts show here while it lasts. */
    fun navStarted(ctx: Context) {
        if (!available(ctx)) return
        runCatching { ctx.sendBroadcast(Intent(NAV_STARTED).setPackage(PACKAGE)) }
        if (alertReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val a = GhostAlert(i.getStringExtra("category") ?: "other", i.getStringExtra("vendor") ?: "", i.getStringExtra("device") ?: "",
                        i.getDoubleExtra("confidence", 0.0), i.getStringExtra("reason") ?: "", i.getLongExtra("time", System.currentTimeMillis()))
                    _alert.value = a
                    main.postDelayed({ if (_alert.value === a) _alert.value = null }, ALERT_SHOW_MS)
                }
            }
            runCatching {
                ContextCompat.registerReceiver(ctx.applicationContext, r, IntentFilter(ACTION_ALERT), PERMISSION, null, ContextCompat.RECEIVER_EXPORTED)
                alertReceiver = r
            }
        }
    }

    fun navStopped(ctx: Context) {
        alertReceiver?.let { r -> runCatching { ctx.applicationContext.unregisterReceiver(r) } }
        alertReceiver = null
        _alert.value = null
        if (available(ctx)) runCatching { ctx.sendBroadcast(Intent(NAV_STOPPED).setPackage(PACKAGE)) }
    }

    /** Sightings the route passes within their radius. */
    fun passed(points: List<LatLon>, sightings: List<Sighting>): List<Sighting> {
        if (points.size < 2 || sightings.isEmpty()) return emptyList()
        return sightings.filter { s ->
            val f = LocalFrame(s.pos)
            (0 until points.size - 1).any { i ->
                val a = points[i]; val b = points[i + 1]
                Planar.pointSegDistance(0.0, 0.0, f.x(a), f.y(a), f.x(b), f.y(b)).first <= s.radiusM
            }
        }
    }

    /**
     * Soft avoidance of mobile sightings (a penalty, never an exclusion): among the plan's options within the detour
     * budget, prefer one that passes fewer sightings, but only if it crosses no more cameras than the chosen one and
     * costs at most [penaltyS] more per sighting avoided. Fewest cameras' guarantee about OSM cameras is untouched.
     */
    fun preferAround(plan: Plan, sightings: List<Sighting>, penaltyS: Double = 120.0): Plan {
        if (sightings.isEmpty()) return plan
        val chosen = plan.chosen
        val passedBy = plan.options.associate { it.kind to passed(it.route.points, sightings).size }
        val mine = passedBy[chosen.kind] ?: 0
        if (mine == 0) return plan
        fun cost(o: RouteOption) = o.route.durationS + penaltyS * (passedBy[o.kind] ?: 0)
        val better = plan.options.filter { it.kind != chosen.kind && it.withinBudget && it.cameras <= chosen.cameras && (passedBy[it.kind] ?: 0) < mine }
            .minByOrNull(::cost)?.takeIf { cost(it) < cost(chosen) } ?: return plan
        return plan.copy(selected = better.kind)
    }

}

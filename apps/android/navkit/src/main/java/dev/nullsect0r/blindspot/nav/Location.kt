package dev.nullsect0r.blindspot.nav

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.nav.Fix

/**
 * Location without Google Play Services (PLAN §3): AOSP's fused provider when the phone has one
 * (microG provides it too), else raw GPS. Nothing leaves the phone.
 */
class LocationSource(private val ctx: Context) {
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private var listener: LocationListener? = null
    private var gnss: GnssStatus.Callback? = null

    val provider: String get() = if (Build.VERSION.SDK_INT >= 31 && lm.allProviders.contains(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER

    @SuppressLint("MissingPermission")
    fun start(onFix: (Fix) -> Unit, onSatellites: ((Int) -> Unit)? = null) {
        stop()
        var last: Fix? = null
        val l = LocationListener { loc ->
            // Some providers (and emulators) leave out speed and bearing: derive them from the last fix.
            var f = loc.toFix()
            val prev = last
            if (prev != null && f.timeMs > prev.timeMs) {
                val d = dev.nullsect0r.blindspot.core.geo.Geo.distance(prev.pos, f.pos)
                val dt = (f.timeMs - prev.timeMs) / 1000.0
                // Missing, or zero while clearly moving (emulators and some chipsets report 0).
                val moving = d > 5 && dt in 0.2..10.0
                if ((f.speedMps == null || f.speedMps == 0.0) && moving) f = f.copy(speedMps = d / dt)
                if ((f.bearingDeg == null || (f.bearingDeg == 0.0 && moving))) f = f.copy(bearingDeg = if (d > 3) dev.nullsect0r.blindspot.core.geo.Geo.bearing(prev.pos, f.pos) else prev.bearingDeg)
            }
            // The same fix twice (fused and GPS both deliver it): drop the copy.
            if (prev != null && dev.nullsect0r.blindspot.core.geo.Geo.distance(prev.pos, f.pos) < 1 && (f.timeMs - prev.timeMs) < 900) return@LocationListener
            last = f
            onFix(f)
        }
        listener = l
        val cb = if (onSatellites != null && Build.VERSION.SDK_INT >= 30) object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                onSatellites((0 until status.satelliteCount).count { status.usedInFix(it) })
            }
        } else null
        gnss = cb
        // Registering is a binder call too, and the GNSS one blocked the main thread for 5 s on an emulator (an ANR
        // when free drive started): same single thread as stop(), so the two stay in order. Callbacks still arrive
        // on the main thread.
        WORKER.execute {
            runCatching { lm.requestLocationUpdates(provider, 1000L, 0f, l, Looper.getMainLooper()) }
            if (provider != LocationManager.GPS_PROVIDER && lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                // Keep the GNSS engine warm for satellite counts.
                runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper()) }
            }
            if (cb != null && Build.VERSION.SDK_INT >= 30) runCatching { lm.registerGnssStatusCallback(ctx.mainExecutor, cb) }
        }
    }

    /** Unregistering is a binder call into the system; never block the UI thread on it (see start). */
    fun stop() {
        val l = listener; val g = gnss
        listener = null; gnss = null
        if (l == null && g == null) return
        WORKER.execute { runCatching { l?.let { lm.removeUpdates(it) } }; runCatching { g?.let { lm.unregisterGnssStatusCallback(it) } } }
    }

    private companion object { val WORKER: java.util.concurrent.Executor = java.util.concurrent.Executors.newSingleThreadExecutor() }

    @SuppressLint("MissingPermission")
    fun lastKnown(): Fix? = runCatching {
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { lm.allProviders.contains(it) }
            .mapNotNull { lm.getLastKnownLocation(it) }
            .maxByOrNull { it.time }?.toFix()
    }.getOrNull()
}

fun Location.toFix() = Fix(
    LatLon(latitude, longitude), time,
    accuracyM = if (hasAccuracy()) accuracy.toDouble() else 20.0,
    speedMps = if (hasSpeed()) speed.toDouble() else null,
    bearingDeg = if (hasBearing()) bearing.toDouble() else null,
)

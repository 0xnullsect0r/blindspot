package dev.nullsect0r.blindspot.ui

import android.content.Context
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.nav.AlertLevel
import dev.nullsect0r.blindspot.core.nav.CameraAlert
import dev.nullsect0r.blindspot.data.Units
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Format {
    fun distance(m: Double, u: Units): String = if (u == Units.IMPERIAL) {
        val ft = m / 0.3048
        when {
            ft < 1000 -> "${(ft / 50).roundToInt() * 50} ft"
            m < 16_093 -> String.format(Locale.US, "%.1f mi", m / 1609.344)
            else -> "${(m / 1609.344).roundToInt()} mi"
        }
    } else when {
        m < 1000 -> "${(m / 10).roundToInt() * 10} m"
        m < 10_000 -> String.format(Locale.US, "%.1f km", m / 1000)
        else -> "${(m / 1000).roundToInt()} km"
    }

    /** Spoken form ("a quarter mile", "400 feet"). */
    fun distanceSpoken(ctx: Context, m: Double, u: Units): String {
        val r = ctx.resources
        return if (u == Units.IMPERIAL) {
            val mi = m / 1609.344
            when {
                m < 300 -> ((m / 0.3048) / 100).roundToInt().times(100).let { r.getQuantityString(R.plurals.spoken_feet, it, it) }
                mi < 0.375 -> r.getString(R.string.spoken_quarter_mile)
                mi < 0.625 -> r.getString(R.string.spoken_half_mile)
                mi < 0.875 -> r.getString(R.string.spoken_three_quarters_mile)
                else -> mi.roundToInt().let { r.getQuantityString(R.plurals.spoken_miles, it, it) }
            }
        } else if (m < 1000) (m / 50).roundToInt().times(50).let { r.getQuantityString(R.plurals.spoken_metres, it, it) }
        else r.getString(R.string.spoken_kilometres, String.format(Locale.US, "%.1f", m / 1000))
    }

    fun duration(s: Double): String {
        val min = (s / 60).roundToInt()
        return if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
    }

    fun signedDuration(s: Double): String {
        val min = (abs(s) / 60).roundToInt()
        val body = if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
        return (if (s >= 0) "+" else "−") + body
    }

    fun speed(mps: Double, u: Units) = if (u == Units.IMPERIAL) (mps * 2.236936).roundToInt().toString() else (mps * 3.6).roundToInt().toString()
    fun speedLimit(kmh: Double, u: Units) = if (u == Units.IMPERIAL) ((kmh / 1.609344) / 5).roundToInt().times(5).toString() else kmh.roundToInt().toString()
    fun speedUnit(u: Units) = if (u == Units.IMPERIAL) "mph" else "km/h"

    fun feet(ft: Int, u: Units) = if (u == Units.IMPERIAL) "$ft ft" else "${(ft * 0.3048).roundToInt()} m"

    fun alertLine(ctx: Context, a: CameraAlert, u: Units): String =
        (a.camera.brand ?: ctx.getString(R.string.alert_camera)) + " · " + distance(a.distanceM, u) + if (a.unavoidable) " · " + ctx.getString(R.string.alert_unavoidable) else ""

    fun alertSpeech(ctx: Context, a: CameraAlert, u: Units): String {
        val who = a.camera.brand?.let { ctx.getString(R.string.alert_brand_camera, it) } ?: ctx.getString(R.string.alert_camera)
        return if (a.level == AlertLevel.NEAR) ctx.getString(R.string.alert_speech_near, who) else ctx.getString(R.string.alert_speech_in, who, distanceSpoken(ctx, a.distanceM, u))
    }

    fun direction(deg: Double) = "${deg.roundToInt()}° ${Geo.cardinal(deg)}"

    fun coords(lat: Double, lon: Double) = String.format(Locale.US, "%.5f, %.5f", lat, lon)

    fun pct(p: Double) = "${p.roundToInt()}%"
}

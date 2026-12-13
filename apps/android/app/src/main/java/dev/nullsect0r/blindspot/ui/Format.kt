package dev.nullsect0r.blindspot.ui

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
    fun distanceSpoken(m: Double, u: Units): String = if (u == Units.IMPERIAL) {
        val mi = m / 1609.344
        when {
            m < 300 -> "${((m / 0.3048) / 100).roundToInt() * 100} feet"
            mi < 0.375 -> "a quarter mile"
            mi < 0.625 -> "half a mile"
            mi < 0.875 -> "three quarters of a mile"
            else -> "${mi.roundToInt()} mile" + if (mi.roundToInt() == 1) "" else "s"
        }
    } else if (m < 1000) "${(m / 50).roundToInt() * 50} metres" else "${String.format(Locale.US, "%.1f", m / 1000)} kilometres"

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

    fun alertLine(a: CameraAlert, u: Units): String =
        (a.camera.brand ?: "Camera") + " · " + distance(a.distanceM, u) + if (a.unavoidable) " · unavoidable" else ""

    fun alertSpeech(a: CameraAlert, u: Units): String {
        val who = a.camera.brand?.let { "$it camera" } ?: "Camera"
        return if (a.level == AlertLevel.NEAR) "$who ahead." else "$who in ${distanceSpoken(a.distanceM, u)}."
    }

    fun direction(deg: Double) = "${deg.roundToInt()}° ${Geo.cardinal(deg)}"

    fun coords(lat: Double, lon: Double) = String.format(Locale.US, "%.5f, %.5f", lat, lon)

    fun pct(p: Double) = "${p.roundToInt()}%"
}

package dev.nullsect0r.blindspot.core.model

import dev.nullsect0r.blindspot.core.geo.LatLon

enum class CameraSource(val wire: String) {
    OSM("osm"), GHOSTKIT("ghostkit"), USER("user");

    companion object {
        fun parse(s: String?, id: String): CameraSource? = when (s) {
            "osm" -> OSM
            "ghostkit" -> GHOSTKIT
            "user" -> USER
            else -> if (id.startsWith("gk:")) GHOSTKIT else null
        }
    }
}

/**
 * One ALPR (docs/spec/camera-feed.md). [directions] are bearings the camera faces; empty means
 * unknown, and the camera becomes a full disc. [ids] lists every source id merged into it.
 */
data class Camera(
    val id: String,
    val pos: LatLon,
    val directions: List<Double> = emptyList(),
    val fovDeg: Double = DEFAULT_FOV,
    val brand: String? = null,
    val operator: String? = null,
    val model: String? = null,
    val zone: String? = null,
    val mount: String? = null,
    val ref: String? = null,
    val startDate: String? = null,
    val source: CameraSource = CameraSource.OSM,
    val confidence: Double = 1.0,
    val lastSeen: String? = null,
    val verified: Boolean = false,
    val ids: List<String> = listOf(id),
    val sources: Set<CameraSource> = setOf(source),
) {
    val lat get() = pos.lat
    val lon get() = pos.lon
    val hasDirection get() = directions.isNotEmpty()

    companion object {
        const val DEFAULT_FOV = 70.0
        fun defaultConfidence(s: CameraSource) = when (s) {
            CameraSource.OSM -> 1.0
            CameraSource.GHOSTKIT -> 0.8
            CameraSource.USER -> 1.0
        }
    }
}

/** The user's zone settings (FlockHopper's slider and switch). */
data class ZoneSettings(
    /** Camera distance in metres: 30–500 ft (9.1–152.4 m), default 75 m. */
    val rangeM: Double = DEFAULT_RANGE_M,
    /** Off: every camera is a full disc. */
    val directional: Boolean = true,
    val fovDeg: Double? = null,
    /** Disc around the pole, always avoided. */
    val poleM: Double = 15.0,
) {
    companion object {
        const val DEFAULT_RANGE_M = 75.0
        const val FT = 0.3048
        val RANGE_FT = 30..500
        fun feetToM(ft: Int) = ft * FT
        fun mToFeet(m: Double) = Math.round(m / FT / 10.0).toInt() * 10
    }
}

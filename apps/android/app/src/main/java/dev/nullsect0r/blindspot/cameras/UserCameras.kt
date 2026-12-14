package dev.nullsect0r.blindspot.cameras

import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import dev.nullsect0r.blindspot.data.UserCamera

/** A camera the user marked, as the camera set holds it. */
fun UserCamera.toCamera() = Camera(
    id = id, pos = LatLon(lat, lon),
    directions = directions.split(';').mapNotNull { it.trim().toDoubleOrNull() },
    brand = brand, operator = operator, source = CameraSource.USER, confidence = 1.0, verified = true,
)

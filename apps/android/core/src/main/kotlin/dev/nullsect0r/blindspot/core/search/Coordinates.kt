package dev.nullsect0r.blindspot.core.search

import dev.nullsect0r.blindspot.core.geo.LatLon

/**
 * Coordinates typed into search: decimal (`45.21, -123.19`), DMS (`45°12'36"N 123°11'24"W`),
 * degrees + decimal minutes, `geo:` URIs and Open Location Codes (full, or short ones
 * relative to a reference point).
 */
object Coordinates {
    fun parse(input: String, reference: LatLon? = null): LatLon? {
        val s = input.trim()
        if (s.isEmpty()) return null
        geo(s)?.let { return it }
        PlusCode.decode(s, reference)?.let { return it }
        decimal(s)?.let { return it }
        return dms(s)
    }

    private fun ok(lat: Double, lon: Double) = if (lat in -90.0..90.0 && lon in -180.0..180.0) LatLon(lat, lon) else null

    fun geo(s: String): LatLon? {
        val m = Regex("""^geo:(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(s) ?: return null
        val lat = m.groupValues[1].toDouble(); val lon = m.groupValues[2].toDouble()
        if (lat == 0.0 && lon == 0.0) return null // geo:0,0?q=... is a query, not a place
        return ok(lat, lon)
    }

    private fun decimal(s: String): LatLon? {
        val m = Regex("""^\s*(-?\d{1,2}(?:\.\d+)?)\s*[, ;]\s*(-?\d{1,3}(?:\.\d+)?)\s*$""").find(s) ?: return null
        return ok(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
    }

    private fun dms(s: String): LatLon? {
        val part = """(\d{1,3})\s*[°d:\s]\s*(?:(\d{1,2}(?:\.\d+)?)\s*['′m:\s]?\s*)?(?:(\d{1,2}(?:\.\d+)?)\s*(?:["″]|''|s)?\s*)?([NSEW])"""
        val m = Regex("""^\s*$part[\s,;]*$part\s*$""", RegexOption.IGNORE_CASE).find(s) ?: return null
        val g = m.groupValues
        fun value(d: String, mi: String, se: String, h: String): Pair<Double, Char> {
            val v = d.toDouble() + (mi.toDoubleOrNull() ?: 0.0) / 60 + (se.toDoubleOrNull() ?: 0.0) / 3600
            val hc = h.uppercase()[0]
            return (if (hc == 'S' || hc == 'W') -v else v) to hc
        }
        val (a, ah) = value(g[1], g[2], g[3], g[4])
        val (b, bh) = value(g[5], g[6], g[7], g[8])
        return when {
            ah in "NS" && bh in "EW" -> ok(a, b)
            ah in "EW" && bh in "NS" -> ok(b, a)
            else -> null
        }
    }
}

/** Open Location Code (plus codes), decode only. */
object PlusCode {
    private const val ALPHABET = "23456789CFGHJMPQRVWX"

    fun decode(raw: String, reference: LatLon? = null): LatLon? {
        val token = raw.trim().split(Regex("""\s+""")).firstOrNull()?.uppercase() ?: return null
        if (!Regex("""^[23456789CFGHJMPQRVWX]{2,8}\+[23456789CFGHJMPQRVWX]{0,7}$""").matches(token)) return null
        val sep = token.indexOf('+')
        if (sep == 8) return center(token)
        val ref = reference ?: return null
        // Short code: recover the missing leading digits from the reference.
        val padding = 8 - sep
        val resolution = Math.pow(20.0, 2.0 - padding / 2)
        val refCode = encode(ref.lat, ref.lon)
        val full = refCode.substring(0, padding) + token
        val c = center(full) ?: return null
        var lat = c.lat; var lon = c.lon
        val half = resolution / 2
        if (ref.lat + half < lat && lat - resolution >= -90) lat -= resolution else if (ref.lat - half > lat && lat + resolution <= 90) lat += resolution
        if (ref.lon + half < lon) lon -= resolution else if (ref.lon - half > lon) lon += resolution
        return LatLon(lat, lon)
    }

    private fun center(code: String): LatLon? {
        val clean = code.replace("+", "")
        var lat = -90.0; var lon = -180.0
        var res = 20.0
        var i = 0
        while (i < minOf(10, clean.length)) {
            val a = ALPHABET.indexOf(clean[i]); val b = ALPHABET.indexOf(clean[i + 1])
            if (a < 0 || b < 0) return null
            lat += a * res; lon += b * res
            i += 2
            if (i < minOf(10, clean.length)) res /= 20
        }
        var latRes = res; var lonRes = res
        if (clean.length > 10) {
            for (k in 10 until clean.length) {
                val v = ALPHABET.indexOf(clean[k]); if (v < 0) return null
                latRes /= 5; lonRes /= 4
                lat += (v / 4) * latRes; lon += (v % 4) * lonRes
            }
        }
        return LatLon((lat + latRes / 2).coerceIn(-90.0, 90.0), (lon + lonRes / 2).coerceIn(-180.0, 180.0))
    }

    fun encode(latIn: Double, lonIn: Double): String {
        var lat = latIn.coerceIn(-90.0, 89.9999999) + 90
        var lon = ((lonIn + 180) % 360 + 360) % 360
        val sb = StringBuilder()
        var res = 20.0
        repeat(5) {
            val a = (lat / res).toInt(); val b = (lon / res).toInt()
            sb.append(ALPHABET[a]).append(ALPHABET[b])
            lat -= a * res; lon -= b * res
            res /= 20
            if (sb.length == 8) sb.append('+')
        }
        return sb.toString()
    }
}

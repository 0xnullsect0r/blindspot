package dev.nullsect0r.blindspot.core.gpx

import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.geo.LatLon
import java.util.Locale

/** GPX 1.1 out (FlockHopper's export: track, route points per instruction, start/end waypoints) and in. */
object Gpx {
    fun write(name: String, route: Route, start: LatLon, end: LatLon, startName: String? = null, endName: String? = null): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append("""<gpx version="1.1" creator="Blindspot" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        sb.append("  <metadata><name>").append(esc(name)).append("</name></metadata>\n")
        wpt(sb, "wpt", start, startName ?: "Start")
        wpt(sb, "wpt", end, endName ?: "Destination")
        sb.append("  <rte><name>").append(esc(name)).append("</name>\n")
        for (s in route.steps) {
            val p = route.points.getOrNull(s.shapeIndex) ?: continue
            sb.append("    ")
            wpt(sb, "rtept", p, s.instruction, inline = true)
        }
        sb.append("  </rte>\n")
        sb.append("  <trk><name>").append(esc(name)).append("</name><trkseg>\n")
        for (p in route.points) sb.append("    <trkpt lat=\"").append(f(p.lat)).append("\" lon=\"").append(f(p.lon)).append("\"/>\n")
        sb.append("  </trkseg></trk>\n</gpx>\n")
        return sb.toString()
    }

    private fun wpt(sb: StringBuilder, tag: String, p: LatLon, name: String, inline: Boolean = false) {
        if (!inline) sb.append("  ")
        sb.append('<').append(tag).append(" lat=\"").append(f(p.lat)).append("\" lon=\"").append(f(p.lon)).append("\"><name>")
            .append(esc(name)).append("</name></").append(tag).append(">\n")
    }

    private fun f(d: Double) = String.format(Locale.ROOT, "%.6f", d)
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    data class Parsed(val name: String?, val track: List<LatLon>, val routePoints: List<LatLon>, val waypoints: List<Pair<String?, LatLon>>)

    /** Lenient reader: tracks, routes and waypoints, any namespace. */
    fun parse(xml: String): Parsed {
        fun points(tag: String, src: String) = Regex("""<(?:\w+:)?$tag\b([^>]*?)(/>|>(.*?)</(?:\w+:)?$tag>)""", RegexOption.DOT_MATCHES_ALL)
            .findAll(src).mapNotNull { m ->
                val attrs = m.groupValues[1]
                val lat = Regex("""lat\s*=\s*["']([-\d.]+)""").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
                val lon = Regex("""lon\s*=\s*["']([-\d.]+)""").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
                val name = Regex("""<(?:\w+:)?name>(.*?)</""", RegexOption.DOT_MATCHES_ALL).find(m.groupValues[3])?.groupValues?.get(1)?.let(::unesc)
                name to LatLon(lat, lon)
            }.toList()
        val name = Regex("""<(?:\w+:)?name>(.*?)</""", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let(::unesc)
        return Parsed(name, points("trkpt", xml).map { it.second }, points("rtept", xml).map { it.second }, points("wpt", xml))
    }

    private fun unesc(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").trim()

    /** Stops for planning from a GPX: its route or track thinned to at most [max] points, start and end kept. */
    fun stops(p: Parsed, max: Int = 10): List<LatLon> {
        val line = p.routePoints.ifEmpty { p.track }.ifEmpty { p.waypoints.map { it.second } }
        if (line.size <= max) return line
        return (0 until max).map { line[(it.toDouble() * (line.size - 1) / (max - 1)).toInt()] }
    }
}

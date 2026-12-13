package dev.nullsect0r.blindspot.core.share

import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.geo.LatLon
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * A plan as a link that opens offline: `blindspot://route?s=45.2,-123.1&v=…&d=45.3,-123.2&o=fewest&r=250&dz=1`
 * (and the same under https://blindspot.aricummings.com/r?…). It carries the inputs, not the
 * line: the receiving phone plans it again on its own packs. Cameras: `blindspot://camera?id=…&ll=…`.
 */
data class RouteLink(
    val stops: List<LatLon>,
    val names: List<String?> = emptyList(),
    val option: OptionKind = OptionKind.FEWEST,
    val rangeFt: Int? = null,
    val directional: Boolean? = null,
) {
    fun toUri(scheme: String = "blindspot://route"): String {
        val q = ArrayList<String>()
        q += "s=" + ll(stops.first())
        stops.drop(1).dropLast(1).forEach { q += "v=" + ll(it) }
        q += "d=" + ll(stops.last())
        names.forEachIndexed { i, n -> if (!n.isNullOrBlank()) q += "n$i=" + URLEncoder.encode(n, "UTF-8") }
        q += "o=" + option.name.lowercase()
        rangeFt?.let { q += "r=$it" }
        directional?.let { q += "dz=" + if (it) 1 else 0 }
        return scheme + "?" + q.joinToString("&")
    }

    companion object {
        private fun ll(p: LatLon) = String.format(Locale.ROOT, "%.5f,%.5f", p.lat, p.lon)

        fun parse(uri: String): RouteLink? {
            val qs = uri.substringAfter('?', "").takeIf { it.isNotEmpty() } ?: return null
            if (!(uri.startsWith("blindspot://route") || uri.contains("blindspot.aricummings.com/r"))) return null
            val params = qs.split('&').mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to URLDecoder.decode(it[1], "UTF-8") } }
            fun p(s: String) = s.split(',').takeIf { it.size == 2 }?.let { runCatching { LatLon(it[0].toDouble(), it[1].toDouble()) }.getOrNull() }
            val s = params.firstOrNull { it.first == "s" }?.second?.let(::p) ?: return null
            val d = params.firstOrNull { it.first == "d" }?.second?.let(::p) ?: return null
            val vias = params.filter { it.first == "v" }.mapNotNull { p(it.second) }
            val stops = listOf(s) + vias + d
            val names = stops.indices.map { i -> params.firstOrNull { it.first == "n$i" }?.second }
            val opt = params.firstOrNull { it.first == "o" }?.second?.let { o -> OptionKind.entries.firstOrNull { it.name.equals(o, true) } } ?: OptionKind.FEWEST
            return RouteLink(stops, names, opt, params.firstOrNull { it.first == "r" }?.second?.toIntOrNull(), params.firstOrNull { it.first == "dz" }?.second?.let { it == "1" })
        }
    }
}

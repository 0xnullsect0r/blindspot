package dev.nullsect0r.blindspot.car.auto

import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.search.Coordinates

/**
 * Where Android Auto's navigate intent points: "Hey Google, navigate to Powell's with Blindspot" arrives as
 * `geo:0,0?q=Powell's`, another app's destination as `geo:45.52,-122.67`. geo: URIs are opaque, so the query is
 * read from the text (Uri.getQueryParameter throws on them), and `+` and `%20` both mean a space.
 */
object CarIntents {
    sealed interface Target
    data class At(val pos: LatLon, val label: String?) : Target
    data class Find(val query: String) : Target

    fun parse(text: String?): Target? {
        if (text.isNullOrBlank() || !text.startsWith("geo:")) return null
        val q = text.substringAfter("?", "").split('&').firstOrNull { it.startsWith("q=") }?.substringAfter("q=")
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }?.trim()?.takeIf { it.isNotEmpty() }
        val label = q?.substringAfter('(', "")?.substringBeforeLast(')')?.trim()?.takeIf { it.isNotEmpty() }
        val bare = q?.substringBefore('(')?.trim()
        // "geo:45.5,-122.6" or "geo:0,0?q=45.5,-122.6(Home)": a place; "geo:0,0?q=Powell's": a search.
        Coordinates.geo(text)?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { return At(it, label) }
        bare?.let { b -> Coordinates.parse(b, null)?.let { return At(it, label) } }
        return bare?.takeIf { it.isNotEmpty() }?.let { Find(it) }
    }
}

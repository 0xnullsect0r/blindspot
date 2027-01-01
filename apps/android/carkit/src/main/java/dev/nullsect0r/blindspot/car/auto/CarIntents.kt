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
        if (text.isNullOrBlank()) return null
        if (text.startsWith("google.navigation:")) return googleNavigation(text)
        if (!text.startsWith("geo:")) return null
        val q = text.substringAfter("?", "").split('&').firstOrNull { it.startsWith("q=") }?.substringAfter("q=")
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }?.trim()?.takeIf { it.isNotEmpty() }
        val label = q?.substringAfter('(', "")?.substringBeforeLast(')')?.trim()?.takeIf { it.isNotEmpty() }
        val bare = q?.substringBefore('(')?.trim()
        // "geo:45.5,-122.6" or "geo:0,0?q=45.5,-122.6(Home)": a place; "geo:0,0?q=Powell's": a search.
        Coordinates.geo(text)?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { return At(it, label) }
        bare?.let { b -> Coordinates.parse(b, null)?.let { return At(it, label) } }
        return bare?.takeIf { it.isNotEmpty() }?.let { Find(it) }
    }

    /**
     * Google's navigation links, which Assistant and other apps send to the default navigation app:
     * `google.navigation:q=Franklin,+NC`, `google.navigation:q=35.18,-83.38&mode=d`, `google.navigation:ll=35.18,-83.38`.
     */
    private fun googleNavigation(text: String): Target? {
        val params = text.substringAfter(':').split('&').mapNotNull { kv ->
            val k = kv.substringBefore('=', ""); val v = kv.substringAfter('=', "")
            if (k.isEmpty()) null else k to (runCatching { java.net.URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)).trim()
        }.toMap()
        params["ll"]?.let { Coordinates.parse(it, null) }?.let { return At(it, params["title"]) }
        val q = params["q"]?.takeIf { it.isNotEmpty() } ?: return null
        return Coordinates.parse(q, null)?.let { At(it, params["title"]) } ?: Find(q)
    }
}

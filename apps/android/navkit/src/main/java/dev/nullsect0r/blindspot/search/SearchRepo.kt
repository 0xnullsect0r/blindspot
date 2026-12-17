package dev.nullsect0r.blindspot.search

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.search.Coordinates
import dev.nullsect0r.blindspot.packs.PackStore
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

enum class ResultKind { COORDINATE, ZIP, STATE, CITY, PLACE, STREET, ADDRESS, POI, SAVED }

data class SearchResult(
    val name: String,
    val detail: String?,
    val pos: LatLon,
    val kind: ResultKind,
    val distanceM: Double? = null,
) {
    /** Fly-to zoom by kind (FlockHopper: city 11, state 7, ZIP 13, else 15). */
    val zoom: Double get() = when (kind) {
        ResultKind.STATE -> 7.0
        ResultKind.CITY -> 11.0
        ResultKind.ZIP -> 13.0
        ResultKind.PLACE -> 13.0
        else -> 15.0
    }
}

/**
 * Offline search (docs/spec/packs.md search.sqlite): FTS5 per installed pack, ranked by text
 * match and distance from the map centre; US ZIP codes from the shared ZCTA table; coordinates
 * and plus codes parsed locally; reverse geocode from the nearest address or street. SQLCipher's
 * SQLite is used because the platform one lacks FTS5; pack files are not encrypted.
 */
class SearchRepo(private val packs: PackStore) {
    // SQLCipher's SQLite needs its native library loaded before the first open; load it here so every
    // app using navkit gets it (Lapboard's first offline search crashed without it). Loading twice is a
    // no-op. JVM tests have no native library: there the first open fails instead, as before.
    init { runCatching { System.loadLibrary("sqlcipher") } }

    private val open = HashMap<String, SQLiteDatabase>()

    private fun db(f: File): SQLiteDatabase? = synchronized(open) {
        if (!f.exists()) return null
        open.getOrPut(f.path) { SQLiteDatabase.openDatabase(f.path, "", null, SQLiteDatabase.OPEN_READONLY, null, null) }
    }

    fun close() = synchronized(open) { open.values.forEach { runCatching { it.close() } }; open.clear() }

    fun search(query: String, near: LatLon?, limit: Int = 20): List<SearchResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        Coordinates.parse(q, near)?.let { return listOf(SearchResult("%.5f, %.5f".format(it.lat, it.lon), "Coordinates", it, ResultKind.COORDINATE)) }
        if (Regex("""^\d{5}$""").matches(q)) zip(q)?.let { return listOf(it) }
        val out = ArrayList<SearchResult>()
        val fts = SearchQuery.ftsQuery(q) ?: return emptyList()
        for (m in packs.installed.value) {
            val d = db(packs.file(m.region, "search.sqlite")) ?: continue
            runCatching {
                d.rawQuery(
                    "SELECT p.name, p.kind, p.lat, p.lon, p.city, p.street, p.housenumber, p.postcode, p.rank, bm25(place_fts) AS s " +
                        "FROM place_fts JOIN place p ON p.id = place_fts.rowid WHERE place_fts MATCH ? ORDER BY s * p.rank LIMIT 1000",
                    arrayOf(fts),
                ).use { c ->
                    while (c.moveToNext()) {
                        val pos = LatLon(c.getDouble(2), c.getDouble(3))
                        val kind = when (c.getString(1)) {
                            "state" -> ResultKind.STATE
                            "city", "town" -> ResultKind.CITY
                            "village", "hamlet", "suburb" -> ResultKind.PLACE
                            "street" -> ResultKind.STREET
                            "address" -> ResultKind.ADDRESS
                            else -> ResultKind.POI
                        }
                        val city = c.getString(4); val street = c.getString(5); val hn = c.getString(6); val pc = c.getString(7)
                        val name = if (kind == ResultKind.ADDRESS) listOfNotNull(hn, street).joinToString(" ").ifBlank { c.getString(0) } else c.getString(0)
                        val detail = when (kind) {
                            ResultKind.ADDRESS -> listOfNotNull(city, pc).joinToString(" ")
                            ResultKind.STREET -> city
                            ResultKind.POI -> listOfNotNull(street?.let { s -> listOfNotNull(hn, s).joinToString(" ") }, city).joinToString(", ")
                            else -> m.name
                        }.takeIf { !it.isNullOrBlank() }
                        out += SearchResult(name, detail, pos, kind, near?.let { Geo.distance(it, pos) })
                    }
                }
            }
        }
        // Rank: exact-prefix names first, then by distance (big places count as close).
        // Punctuation aside, so "powells" counts as the start of "Powell's City of Books".
        fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() || it == ' ' }
        val lower = norm(q)
        // "ne sandy blvd" also as "northeast sandy boulevard", so the street itself comes first.
        val spelled = lower.split(' ').joinToString(" ") { SearchQuery.ABBREV[it] ?: it }
        fun leads(name: String) = norm(name).let { it.startsWith(lower) || it.startsWith(spelled) }
        // The same place from two packs (Portland is inside Washington's 10 km margin) or as node and building: once.
        return out.distinctBy { it.name.lowercase() + it.kind + Math.round(it.pos.lat * 300) + "," + Math.round(it.pos.lon * 300) }
            .sortedBy {
                // Nearness, with exact names counting 5× closer and names that start with the query 2×: an exact
                // "Pike Place" 145 mi away beats "Pike Place NE" at 126, but Powell's City of Books at 0.2 mi
                // beats a shop called just "Powell's" 121 mi away.
                val n = norm(it.name)
                val boost = if (n == lower || n == spelled) 0.2 else if (leads(it.name)) 0.5 else 1.0
                ((it.distanceM ?: 0.0) + 1.0) / weight(it.kind) * boost
            }
            .take(limit)
    }

    private fun weight(k: ResultKind) = when (k) { ResultKind.STATE -> 1000.0; ResultKind.CITY -> 50.0; ResultKind.PLACE -> 10.0; else -> 1.0 }

    fun zip(code: String): SearchResult? {
        val d = db(packs.zipDb) ?: return null
        return runCatching {
            d.rawQuery("SELECT lat, lon, state FROM zip WHERE zip = ?", arrayOf(code)).use { c ->
                if (c.moveToFirst()) SearchResult(code, "ZIP code · ${c.getString(2)}", LatLon(c.getDouble(0), c.getDouble(1)), ResultKind.ZIP) else null
            }
        }.getOrNull()
    }

    /** Offline reverse geocode: the nearest address within 80 m, else the nearest street, else coordinates. */
    fun reverse(p: LatLon): String {
        val m = packs.installedAt(p) ?: return "%.5f, %.5f".format(p.lat, p.lon)
        val d = db(packs.file(m.region, "search.sqlite")) ?: return "%.5f, %.5f".format(p.lat, p.lon)
        // The 3×3 grid cells around the point, written like the index (docs/spec/packs.md).
        val cy = (p.lat * 100).toInt(); val cx = (p.lon * 100).toInt()
        return runCatching {
            d.rawQuery(
                "SELECT label, lat, lon FROM addr WHERE CAST(lat * 100 AS INTEGER) BETWEEN ? AND ? AND CAST(lon * 100 AS INTEGER) BETWEEN ? AND ?",
                arrayOf((cy - 1).toString(), (cy + 1).toString(), (cx - 1).toString(), (cx + 1).toString()),
            ).use { c ->
                var best: String? = null; var bd = Double.MAX_VALUE
                while (c.moveToNext()) { val dd = Geo.distance(p, LatLon(c.getDouble(1), c.getDouble(2))); if (dd < bd) { bd = dd; best = c.getString(0) } }
                best?.takeIf { bd < 150 }
            }
        }.getOrNull() ?: "%.5f, %.5f".format(p.lat, p.lon)
    }

    /** Cameras within [radiusM] of a ZIP's centre (FlockHopper's ZIP lookup, 10 mi). */
    fun zipCentre(code: String): LatLon? = zip(code)?.pos
}

/** The search box's words as an FTS5 query, and the abbreviations it expands. */
object SearchQuery {
    /**
     * Every word as a prefix, with the spellings people type for what OSM spells out: "1600 sw 4th" →
     * `"1600"* AND ("sw"* OR "southwest"*) AND "4th"*`, and a trailing s also as the bare word ("powells" finds
     * Powell's, which the index splits into "powell" and "s").
     */
    fun ftsQuery(q: String): String? {
        val words = q.lowercase().replace("'", "").replace("’", "").split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        // Explicit AND: FTS5 refuses implicit AND next to a parenthesised OR group.
        return words.joinToString(" AND ") { w ->
            val alts = linkedSetOf(w)
            ABBREV[w]?.let { alts += it }
            if (w.length >= 4 && w.endsWith("s") && !w.endsWith("ss")) alts += w.dropLast(1)
            if (alts.size == 1) "\"$w\"*" else alts.joinToString(" OR ", "(", ")") { "\"$it\"*" }
        }
    }

    /** Street abbreviations whose prefix doesn't already match the full word ("st"* finds street, "sw"* not southwest). */
    val ABBREV = mapOf(
        "ne" to "northeast", "nw" to "northwest", "se" to "southeast", "sw" to "southwest",
        "n" to "north", "s" to "south", "e" to "east", "w" to "west",
        "blvd" to "boulevard", "rd" to "road", "dr" to "drive", "ln" to "lane", "ct" to "court", "hwy" to "highway",
        "pkwy" to "parkway", "mt" to "mount", "ft" to "fort", "pl" to "place", "sq" to "square", "ter" to "terrace",
        "cir" to "circle", "trl" to "trail", "fwy" to "freeway", "expy" to "expressway",
    )
}

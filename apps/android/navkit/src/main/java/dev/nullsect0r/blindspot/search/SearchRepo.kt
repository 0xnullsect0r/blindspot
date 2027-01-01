package dev.nullsect0r.blindspot.search

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.search.Coordinates
import dev.nullsect0r.blindspot.core.search.CityState
import dev.nullsect0r.blindspot.core.search.PlaceQuery
import dev.nullsect0r.blindspot.core.search.PoiCategory
import dev.nullsect0r.blindspot.core.search.PoiSearch
import dev.nullsect0r.blindspot.core.search.RouteCorridor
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
    /** What kind of place it is, when known (a category search, or a pack that indexes categories). */
    val category: PoiCategory? = null,
    /** Open now, when the pack has opening hours for it; null = unknown. */
    val open: Boolean? = null,
    /** Metres along the route, for a search along the route. */
    val alongM: Double? = null,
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

    /**
     * One search at a time, and never a close during one: the search box starts a search per keystroke and a
     * cancelled coroutine's search keeps running on its IO thread, so searches overlapped on the same SQLCipher
     * connections, and a pack update could close a database under a running cursor (v0.1.26 crash reports).
     */
    private val lock = Any()

    fun close() = synchronized(lock) { synchronized(open) { open.values.forEach { runCatching { it.close() } }; open.clear() } }

    /**
     * The search box. Coordinates, plus codes and ZIP codes are parsed; "food", "gas near me", "cofee" search a
     * category ([PoiSearch]); anything else is a name search, nearest first. With [along] (a route's points), only
     * places beside the route count, in route order.
     */
    fun search(query: String, near: LatLon?, limit: Int = 20, along: List<LatLon>? = null): List<SearchResult> = synchronized(lock) {
        // Whatever a pack throws (a damaged file, an FTS syntax the index refuses), the search box gets no results, not a crash.
        runCatching { searchLocked(query, near, limit, along) }.getOrDefault(emptyList())
    }

    private fun searchLocked(query: String, near: LatLon?, limit: Int, along: List<LatLon>?): List<SearchResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        Coordinates.parse(q, near)?.let { return listOf(SearchResult("%.5f, %.5f".format(it.lat, it.lon), "Coordinates", it, ResultKind.COORDINATE)) }
        if (Regex("""^\d{5}$""").matches(q)) zip(q)?.let { return listOf(it) }
        val corridor = along?.takeIf { it.size >= 2 }?.let { RouteCorridor(it) }
        // "Franklin, North Carolina": the town first, then what else matches.
        if (corridor == null) PlaceQuery.cityState(q)?.let { cs ->
            val towns = settlements(cs, near)
            if (towns.isNotEmpty()) return (towns + byName(q, near, null, limit)).distinctBy { key(it) }.take(limit)
        }
        val pq = PoiSearch.parse(q)
        val cat = pq.category
        val out = if (cat != null) {
            val places = category(cat, near, along, corridor, limit)
            when {
                pq.exact && places.isNotEmpty() -> places
                // A guessed category ("barr"): names that match come first, then the category.
                else -> (byName(q, near, corridor, 5) + places).distinctBy { key(it) }
            }
        } else byName(pq.text.ifEmpty { q }, near, corridor, limit)
        return if (corridor != null) out.sortedBy { it.alongM ?: Double.MAX_VALUE }.take(limit) else out.take(limit)
    }

    /** Cities, towns and villages named like [cs]'s place, the state's own pack first ([PlaceQuery.order]). */
    private fun settlements(cs: CityState, near: LatLon?): List<SearchResult> {
        val fts = SearchQuery.ftsQuery(cs.place) ?: return emptyList()
        val kinds = PlaceQuery.SETTLEMENTS.joinToString(",") { "'$it'" }
        val cands = ArrayList<Triple<SearchResult, Int, Boolean>>()
        for (m in packs.installed.value) {
            val d = db(packs.file(m.region, "search.sqlite")) ?: continue
            val inState = cs.matchesPack(m.region, m.name)
            runCatching {
                d.rawQuery("SELECT $COLS, NULL, p.rank FROM place_fts JOIN place p ON p.id = place_fts.rowid WHERE place_fts MATCH ? AND p.kind IN ($kinds) LIMIT 200",
                    arrayOf("name : ($fts)")).use { c ->
                    while (c.moveToNext()) {
                        val pos = LatLon(c.getDouble(2), c.getDouble(3))
                        val r = row(c, m.name, near, pos)
                        cands += Triple(r.copy(detail = if (inState) cs.state else r.detail), c.getInt(9), inState)
                    }
                }
            }
        }
        // Only names that are the place ("Franklin"), or start with it ("Franklinville"), and at most five.
        val p = PoiSearch.norm(cs.place)
        return PlaceQuery.order(cands.filter { PoiSearch.norm(it.first.name).startsWith(p) }, { it.first.name }, { it.second }, { it.third }, cs.place)
            .map { it.first }.distinctBy { key(it) }.take(5)
    }

    private fun key(r: SearchResult) = r.name.lowercase() + r.kind + Math.round(r.pos.lat * 300) + "," + Math.round(r.pos.lon * 300)

    private val hasCat = HashMap<String, Boolean>()

    /** Packs built since categories were indexed have `place.cat` (docs/spec/packs.md). */
    private fun hasCat(f: File, d: SQLiteDatabase): Boolean = synchronized(hasCat) {
        hasCat.getOrPut(f.path) { runCatching { d.rawQuery("PRAGMA table_info(place)", null).use { c -> var y = false; while (c.moveToNext()) if (c.getString(1) == "cat") y = true; y } }.getOrDefault(false) }
    }

    private val COLS = "p.name, p.kind, p.lat, p.lon, p.city, p.street, p.housenumber, p.postcode"

    /**
     * Places of a category, nearest first: around [near] in widening boxes (8, 30, 100 km) until there are enough,
     * or along a route. Packs with categories match by tag; older packs by the words and brands in names.
     */
    private fun category(cat: PoiCategory, near: LatLon?, along: List<LatLon>?, corridor: RouteCorridor?, limit: Int): List<SearchResult> {
        val boxes: List<BBox?> = when {
            corridor != null -> listOf(BBox.of(along!!).expand(2000.0))
            near != null -> listOf(8_000.0, 30_000.0, 100_000.0).map { BBox.of(listOf(near)).expand(it) }
            else -> listOf(null)
        }
        val byTag = cat.osm.joinToString(",") { "'" + it.replace("'", "") + "'" }
        var found: List<SearchResult> = emptyList()
        for (box in boxes) {
            val out = ArrayList<SearchResult>()
            for (m in packs.installed.value) {
                val f = packs.file(m.region, "search.sqlite")
                val d = db(f) ?: continue
                if (box != null && !m.box.intersects(box)) continue
                val inBox = if (box == null) "" else " AND p.lat BETWEEN ${box.south} AND ${box.north} AND p.lon BETWEEN ${box.west} AND ${box.east}"
                val tagged = hasCat(f, d)
                val sql = "SELECT $COLS, ${if (tagged) "p.cat" else "NULL"} FROM place_fts JOIN place p ON p.id = place_fts.rowid " +
                    "WHERE place_fts MATCH ? AND p.kind = 'poi'$inBox" +
                    (if (tagged) " UNION SELECT $COLS, p.cat FROM place p WHERE p.cat IN ($byTag)$inBox" else "") + " LIMIT 5000"
                runCatching {
                    d.rawQuery(sql, arrayOf("name : (${cat.ftsQuery()})")).use { c ->
                        while (c.moveToNext()) {
                            val pos = LatLon(c.getDouble(2), c.getDouble(3))
                            val a = corridor?.along(pos); if (corridor != null && a == null) continue
                            out += row(c, m.name, near, pos).copy(category = categoryOf(c.getString(8)) ?: cat, alongM = a)
                        }
                    }
                }
            }
            found = out.distinctBy { key(it) }.sortedBy { it.distanceM ?: 0.0 }
            if (found.size >= limit) break
        }
        return found
    }

    private fun categoryOf(tag: String?): PoiCategory? = tag?.let { t -> PoiCategory.entries.firstOrNull { t in it.osm } }

    private fun row(c: android.database.Cursor, packName: String, near: LatLon?, pos: LatLon): SearchResult {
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
            else -> packName
        }.takeIf { !it.isNullOrBlank() }
        return SearchResult(name, detail, pos, kind, near?.let { Geo.distance(it, pos) })
    }

    /**
     * Name search over every pack: the best text matches anywhere, plus every match within 40 km of [near] (so a
     * brand's nearest branch isn't lost among a thousand far ones). Nothing found: each word is corrected to the
     * nearest word in the index ("burnsdie" → burnside) and the search runs once more.
     */
    private fun byName(q: String, near: LatLon?, corridor: RouteCorridor?, limit: Int, retry: Boolean = true): List<SearchResult> {
        val fts = SearchQuery.ftsQuery(q) ?: return emptyList()
        val out = ArrayList<SearchResult>()
        val local = near?.let { BBox.of(listOf(it)).expand(40_000.0) }
        for (m in packs.installed.value) {
            val f = packs.file(m.region, "search.sqlite")
            val d = db(f) ?: continue
            val tagged = hasCat(f, d)
            val cat = if (tagged) "p.cat" else "NULL"
            fun run(sql: String) = runCatching {
                d.rawQuery(sql, arrayOf(fts)).use { c ->
                    while (c.moveToNext()) {
                        val pos = LatLon(c.getDouble(2), c.getDouble(3))
                        val a = corridor?.along(pos); if (corridor != null && a == null) continue
                        out += row(c, m.name, near, pos).copy(category = categoryOf(c.getString(8)), alongM = a)
                    }
                }
            }
            run("SELECT $COLS, $cat FROM place_fts JOIN place p ON p.id = place_fts.rowid WHERE place_fts MATCH ? ORDER BY bm25(place_fts) * p.rank LIMIT 1000")
            if (local != null && m.box.intersects(local)) run(
                "SELECT $COLS, $cat FROM place_fts JOIN place p ON p.id = place_fts.rowid WHERE place_fts MATCH ? " +
                    "AND p.lat BETWEEN ${local.south} AND ${local.north} AND p.lon BETWEEN ${local.west} AND ${local.east} LIMIT 2000",
            )
        }
        if (out.isEmpty() && retry) {
            val fixed = q.lowercase().split(Regex("""\s+""")).map { w -> correct(w) ?: w }.joinToString(" ")
            return if (fixed != q.lowercase()) byName(fixed, near, corridor, limit, retry = false) else emptyList()
        }
        // "ne sandy blvd" also as "northeast sandy boulevard", so the street itself comes first.
        val spelled = PoiSearch.norm(q).split(' ').joinToString(" ") { SearchQuery.ABBREV[it] ?: it }
        // The same place from two packs (Portland is inside Washington's 10 km margin) or as node and building: once.
        return out.distinctBy { key(it) }
            .sortedBy { minOf(PoiSearch.nameScore(it.name, q, it.distanceM, weight(it.kind)), PoiSearch.nameScore(it.name, spelled, it.distanceM, weight(it.kind))) }
            .take(limit)
    }

    /** The index word nearest [w] (one typo, two for long words), from each pack's FTS vocabulary. */
    private fun correct(w: String): String? {
        if (w.length < 4 || w.any { it.isDigit() }) return null
        val vocab = ArrayList<Pair<String, Int>>()
        for (m in packs.installed.value) {
            val d = db(packs.file(m.region, "search.sqlite")) ?: continue
            runCatching {
                d.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS temp.bs_vocab USING fts5vocab(main, 'place_fts', 'row')")
                // Words starting with the same letter: a first-letter typo is rare and the scan stays small.
                // Lengths inline: rawQuery binds text, and SQLite orders every number before every text.
                d.rawQuery("SELECT term, doc FROM temp.bs_vocab WHERE term >= ? AND term < ? AND length(term) BETWEEN ${w.length - 2} AND ${w.length + 2} LIMIT 50000",
                    arrayOf(w.take(1), w.take(1) + "\uffff")).use { c ->
                    while (c.moveToNext()) vocab += c.getString(0) to c.getInt(1)
                }
            }
        }
        return PoiSearch.correct(w, vocab)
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

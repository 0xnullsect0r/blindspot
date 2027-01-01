package dev.nullsect0r.blindspot.core.search

import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * A kind of place people search for the way they would on Google Maps ("food", "gas", "coffee near me").
 *
 * [words] are what people type for it (typos within an edit or two still match); [nameTerms] are words and
 * brands found in the names of such places, as FTS5 phrases (the index splits "McDonald's" into "mcdonald" and
 * "s"): packs built before categories were indexed are searched by name. [osm] are the OSM `key=value` tags the
 * pack's `place.cat` column holds for packs that have it.
 */
enum class PoiCategory(val words: List<String>, val nameTerms: List<String>, val osm: List<String>) {
    FOOD(
        listOf("food", "restaurant", "restaurants", "eat", "eats", "dinner", "lunch", "breakfast", "brunch", "takeout", "dining", "fast food", "burger", "burgers", "hungry"),
        listOf(
            "restaurant", "grill", "diner", "kitchen", "bistro", "eatery", "cafe", "cantina", "taqueria", "taco", "tacos", "burger", "burgers",
            "pizza", "pizzeria", "sushi", "thai", "pho", "ramen", "noodle", "noodles", "bbq", "barbecue", "deli", "steakhouse", "wings", "chicken",
            "sandwich", "sandwiches", "teriyaki", "curry", "burrito", "mexican", "chinese", "indian", "italian", "buffet", "bagel", "donut", "doughnut",
            "mcdonald", "burger king", "wendy", "subway", "taco bell", "chipotle", "chick fil a", "kfc", "pizza hut", "domino", "papa john",
            "little caesar", "panda express", "jack in the box", "carl s jr", "sonic drive", "arby", "dairy queen", "in n out", "five guys", "popeyes",
            "panera", "olive garden", "applebee", "denny", "ihop", "red robin", "buffalo wild wings", "jersey mike", "jimmy john", "qdoba",
            "del taco", "el pollo loco", "wingstop", "whataburger", "culver", "zaxby", "raising cane", "shake shack", "waffle house",
            "cracker barrel", "chili s", "outback", "texas roadhouse", "white castle", "hardee", "bojangles", "krispy kreme", "dunkin",
        ),
        listOf("amenity=restaurant", "amenity=fast_food", "amenity=food_court", "amenity=cafe"),
    ),
    PIZZA(listOf("pizza", "pizzas", "pizzeria"), listOf("pizza", "pizzeria", "domino", "papa john", "little caesar", "papa murphy", "round table", "mod pizza", "blaze pizza"), listOf("cuisine=pizza")),
    COFFEE(
        listOf("coffee", "cafe", "cafes", "espresso", "latte", "coffee shop"),
        listOf("coffee", "cafe", "espresso", "starbucks", "dutch bros", "dunkin", "peet", "tim horton", "caribou", "coffee bean", "stumptown", "black rock"),
        listOf("amenity=cafe", "cuisine=coffee_shop"),
    ),
    GAS(
        listOf("gas", "gas station", "gas stations", "fuel", "petrol", "diesel", "fill up"),
        listOf(
            "gas", "fuel", "shell", "chevron", "arco", "76", "exxon", "mobil", "texaco", "sinclair", "valero", "marathon", "speedway", "circle k",
            "conoco", "phillips 66", "sunoco", "citgo", "bp", "costco gasoline", "safeway fuel", "fred meyer fuel", "pilot", "flying j", "love s travel",
            "loves travel", "maverik", "quiktrip", "wawa", "sheetz", "casey s", "kum go", "racetrac", "murphy usa", "holiday", "cenex", "space age", "astro",
        ),
        listOf("amenity=fuel"),
    ),
    CHARGING(
        listOf("charging", "charger", "chargers", "ev", "ev charging", "charging station", "supercharger", "electric"),
        listOf("charging", "charger", "supercharger", "electrify america", "chargepoint", "evgo", "blink", "tesla", "volta"),
        listOf("amenity=charging_station"),
    ),
    PARKING(listOf("parking", "parking lot", "garage", "car park", "park and ride"), listOf("parking", "garage", "park ride", "park and ride", "smartpark"), listOf("amenity=parking")),
    GROCERIES(
        listOf("groceries", "grocery", "grocery store", "supermarket", "market", "food store"),
        listOf(
            "grocery", "groceries", "market", "supermarket", "foods", "safeway", "kroger", "fred meyer", "qfc", "albertsons", "whole foods", "trader joe",
            "winco", "walmart", "target", "costco", "aldi", "publix", "new seasons", "natural grocers", "sprouts", "h e b", "heb", "wegmans", "food lion",
            "giant", "meijer", "hy vee", "smith s", "ralphs", "vons", "save mart", "raley", "stop shop", "market of choice", "grocery outlet",
        ),
        listOf("shop=supermarket", "shop=grocery", "shop=convenience"),
    ),
    PHARMACY(listOf("pharmacy", "pharmacies", "drugstore", "drug store", "chemist"), listOf("pharmacy", "drug", "walgreens", "cvs", "rite aid", "bartell"), listOf("amenity=pharmacy", "shop=chemist")),
    HOTEL(listOf("hotel", "hotels", "motel", "motels", "lodging", "inn", "stay"), listOf("hotel", "motel", "inn", "lodge", "suites", "marriott", "hilton", "hampton", "holiday inn", "best western", "super 8", "motel 6", "la quinta", "comfort inn", "days inn", "courtyard", "hyatt"), listOf("tourism=hotel", "tourism=motel", "tourism=guest_house")),
    ATM(listOf("atm", "atms", "cash", "bank", "banks"), listOf("atm", "bank", "credit union", "chase", "wells fargo", "us bank", "bank of america"), listOf("amenity=atm", "amenity=bank")),
    BAR(listOf("bar", "bars", "pub", "pubs", "brewery", "breweries", "beer", "drinks", "taproom"), listOf("bar", "pub", "tavern", "brewery", "brewing", "taproom", "saloon", "lounge", "alehouse"), listOf("amenity=bar", "amenity=pub", "craft=brewery")),
    PARK(listOf("park", "parks", "playground"), listOf("park", "playground"), listOf("leisure=park", "leisure=playground")),
    HOSPITAL(listOf("hospital", "hospitals", "er", "emergency room", "urgent care", "clinic"), listOf("hospital", "medical center", "urgent care", "clinic", "emergency"), listOf("amenity=hospital", "amenity=clinic")),
    RESTROOM(listOf("restroom", "restrooms", "bathroom", "toilet", "toilets", "rest area", "rest stop"), listOf("rest area", "restroom", "toilets", "rest stop", "welcome center"), listOf("amenity=toilets", "highway=rest_area")),
    ;

    /** The category's name terms as an FTS5 query: any of them, each as a prefix. */
    fun ftsQuery(): String = nameTerms.joinToString(" OR ") { "\"$it\"*" }
}

/** What a search box string asks for. */
data class PoiQuery(
    /** The category asked for, when the words name one ("pizza near me", "resturants"). */
    val category: PoiCategory?,
    /** The words left for a name search, without "near me" and the like. */
    val text: String,
    /** "near me", "nearby": rank by distance only. */
    val nearby: Boolean,
    /** The category came from the words as typed, not from a typo or a half-typed word. */
    val exact: Boolean = true,
)

object PoiSearch {
    private val NEAR = listOf("near me", "nearby", "near by", "around me", "around here", "near here", "close by", "closest", "nearest", "close to me", "in the area")
    private val FILLER = setOf("a", "an", "the", "some", "good", "best", "cheap", "open", "now", "find", "me", "places", "place", "spots", "spot", "shop", "shops", "station", "stations", "store", "stores", "near")

    fun norm(t: String) = t.lowercase().replace("'", "").replace("’", "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /**
     * "pizza near me" → PIZZA, nearby. "cofee" → COFFEE (one typo). "gas station" → GAS. "laurelhurst park" stays a
     * name search (a word that names no category). A category wins only when every word but filler belongs to it.
     */
    fun parse(query: String): PoiQuery {
        var q = " " + norm(query) + " "
        var nearby = false
        for (n in NEAR) if (q.contains(" $n ")) { q = q.replace(" $n ", " "); nearby = true }
        val text = q.trim().replace(Regex(" +"), " ")
        val words = text.split(' ').filter { it.isNotEmpty() && it !in FILLER }
        if (words.isEmpty()) return PoiQuery(null, text, nearby)
        val phrase = words.joinToString(" ")
        // Whole phrase first ("gas station", "fast food"), then every word on its own.
        fun exact(w: String) = PoiCategory.entries.any { w in it.words }
        category(phrase, last = true)?.let { return PoiQuery(it, text, nearby, exact(phrase)) }
        val cats = words.mapIndexed { i, w -> category(w, last = i == words.lastIndex) }
        val c = cats.firstOrNull()
        return if (c != null && cats.all { it == c }) PoiQuery(c, text, nearby, words.all(::exact)) else PoiQuery(null, text, nearby)
    }

    /** The category a word or phrase names: exact first, then a typo, then (while typing the last word) a prefix. */
    fun category(w: String, last: Boolean = false): PoiCategory? {
        PoiCategory.entries.firstOrNull { w in it.words }?.let { return it }
        if (w.length >= 4) {
            val max = if (w.length >= 7) 2 else 1
            PoiCategory.entries.flatMap { c -> c.words.map { c to edits(w, it) } }.filter { it.second <= max }.minByOrNull { it.second }?.let { return it.first }
        }
        if (last && w.length >= 4) PoiCategory.entries.firstOrNull { c -> c.words.any { it.startsWith(w) } }?.let { return it }
        return null
    }

    /** Levenshtein distance, with an adjacent swap counting as one ("cofefe"). */
    fun edits(a: String, b: String): Int {
        if (abs(a.length - b.length) > 2) return 3
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    /** The closest word in [vocab] to [w] within one edit (two for long words); null when none is close. */
    fun correct(w: String, vocab: Collection<Pair<String, Int>>): String? {
        if (w.length < 4) return null
        val max = if (w.length >= 7) 2 else 1
        return vocab.asSequence().filter { it.first != w }.map { Triple(it.first, edits(w, it.first), it.second) }.filter { it.second <= max }
            .sortedWith(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third }).firstOrNull()?.first
    }

    /**
     * Rank for a name search: nearness, with an exact name counting 5× closer and a name that starts with the query
     * 2× (FlockHopper's feel: "Powell's City of Books" 0.2 mi away beats a "Powell's" 121 mi away). Lower is better.
     */
    fun nameScore(name: String, query: String, distanceM: Double?, weight: Double): Double {
        val n = norm(name); val q = norm(query)
        val boost = if (n == q) 0.2 else if (n.startsWith(q)) 0.5 else if (n.split(' ').any { it.startsWith(q) }) 0.8 else 1.0
        return ((distanceM ?: 0.0) + 1.0) / weight * boost
    }
}

/**
 * The strip along a route that "search along the route" keeps: places within [widthM] of the line, ordered by
 * how far along the route they are. Grid cells of ~1 km hold the route's samples, so a four-state route checks
 * thousands of places quickly.
 */
class RouteCorridor(route: List<LatLon>, private val widthM: Double = 1500.0) {
    private val cell = 0.01
    private val cells = HashMap<Long, Int>()   // cell → along-route metres of the first sample in it

    init {
        var along = 0.0
        var prev: LatLon? = null
        for (p in route) {
            prev?.let { a ->
                val d = Geo.distance(a, p)
                val n = (d / 250).toInt()
                for (k in 1..n) add(LatLon(a.lat + (p.lat - a.lat) * k / (n + 1), a.lon + (p.lon - a.lon) * k / (n + 1)), along + d * k / (n + 1))
                along += d
            }
            add(p, along)
            prev = p
        }
    }

    private fun key(lat: Double, lon: Double) = floor(lat / cell).toLong() * 100_000 + floor(lon / cell).toLong()
    private fun add(p: LatLon, along: Double) { cells.putIfAbsent(key(p.lat, p.lon), along.toInt()) }

    /** How far along the route [p] is, or null when it's off the corridor. */
    fun along(p: LatLon): Double? {
        val r = (widthM / 1000.0).toInt().coerceAtLeast(1)
        var best: Int? = null
        for (dy in -r..r) for (dx in -r..r) {
            cells[key(p.lat + dy * cell, p.lon + dx * cell)]?.let { a -> if (best == null || a < best!!) best = a }
        }
        return best?.toDouble()
    }
}

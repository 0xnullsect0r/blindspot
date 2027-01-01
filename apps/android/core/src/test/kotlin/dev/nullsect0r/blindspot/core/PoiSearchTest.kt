package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.search.PoiCategory
import dev.nullsect0r.blindspot.core.search.PoiSearch
import dev.nullsect0r.blindspot.core.search.RouteCorridor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Google-Maps-style queries (Ari searched "food" nearby and got nothing useful). */
class PoiSearchTest {
    @Test fun categoryWordsAndSynonyms() {
        assertEquals(PoiCategory.FOOD, PoiSearch.parse("food").category)
        assertEquals(PoiCategory.FOOD, PoiSearch.parse("Restaurants").category)
        assertEquals(PoiCategory.GAS, PoiSearch.parse("gas").category)
        assertEquals(PoiCategory.GAS, PoiSearch.parse("gas station").category)
        assertEquals(PoiCategory.GAS, PoiSearch.parse("fuel").category)
        assertEquals(PoiCategory.COFFEE, PoiSearch.parse("coffee").category)
        assertEquals(PoiCategory.GROCERIES, PoiSearch.parse("grocery store").category)
        assertEquals(PoiCategory.CHARGING, PoiSearch.parse("EV charging").category)
        assertEquals(PoiCategory.PARKING, PoiSearch.parse("parking").category)
    }

    @Test fun nearMeIsStrippedAndMeansNearby() {
        val q = PoiSearch.parse("pizza near me")
        assertEquals(PoiCategory.PIZZA, q.category)
        assertTrue(q.nearby)
        assertEquals(PoiCategory.COFFEE, PoiSearch.parse("coffee nearby").category)
        assertEquals(PoiCategory.GAS, PoiSearch.parse("nearest gas station").category)
        assertEquals(PoiCategory.FOOD, PoiSearch.parse("good food near me").category)
    }

    @Test fun typosAndPartialWords() {
        assertEquals(PoiCategory.FOOD, PoiSearch.parse("resturants").category)
        assertEquals(PoiCategory.COFFEE, PoiSearch.parse("cofee").category)
        assertEquals(PoiCategory.PIZZA, PoiSearch.parse("piza").category)
        assertEquals(PoiCategory.PHARMACY, PoiSearch.parse("pharmcy").category)
        // While typing: the last word as a prefix.
        assertEquals(PoiCategory.FOOD, PoiSearch.parse("restau").category)
        assertEquals(PoiCategory.GROCERIES, PoiSearch.parse("groc").category)
        // A guessed category also searches names (a "Barr Road" isn't lost to bars).
        assertEquals(false, PoiSearch.parse("barr").exact)
        assertEquals(true, PoiSearch.parse("coffee near me").exact)
    }

    @Test fun namesStayNameSearches() {
        assertNull(PoiSearch.parse("Powell's City of Books").category)
        assertNull(PoiSearch.parse("laurelhurst park").category)
        assertNull(PoiSearch.parse("1600 SW 4th").category)
        assertNull(PoiSearch.parse("starbucks").category) // a brand: found by name, nearest first
        assertEquals("starbucks", PoiSearch.parse("starbucks near me").text)
        assertEquals(PoiCategory.PARK, PoiSearch.parse("park").category)
    }

    @Test fun categoryQueriesIncludeBrands() {
        val gas = PoiCategory.GAS.ftsQuery()
        assertTrue("\"shell\"*" in gas && "\"chevron\"*" in gas && "\"arco\"*" in gas)
        assertTrue("\"mcdonald\"*" in PoiCategory.FOOD.ftsQuery())
        assertTrue("\"starbucks\"*" in PoiCategory.COFFEE.ftsQuery())
        // Every term is a valid FTS5 phrase: letters, digits and spaces only.
        PoiCategory.entries.flatMap { it.nameTerms }.forEach { assertTrue(Regex("^[a-z0-9 ]+$").matches(it), it) }
    }

    @Test fun spellingCorrectionPrefersCommonWords() {
        val vocab = listOf("powell" to 40, "powel" to 1, "burnside" to 90, "burnsid" to 1)
        assertEquals("burnside", PoiSearch.correct("burnsdie", vocab))
        assertEquals("powell", PoiSearch.correct("powll", vocab))
        assertNull(PoiSearch.correct("xyzzy", vocab))
        assertEquals(1, PoiSearch.edits("cofefe", "coffee"))
    }

    @Test fun nearerAndBetterMatchesRankFirst() {
        // Lower is better.
        val near = PoiSearch.nameScore("Starbucks", "starbucks", 400.0, 1.0)
        val far = PoiSearch.nameScore("Starbucks", "starbucks", 40_000.0, 1.0)
        assertTrue(near < far)
        val exactFar = PoiSearch.nameScore("Powell's", "powells", 190_000.0, 1.0)
        val prefixNear = PoiSearch.nameScore("Powell's City of Books", "powells", 300.0, 1.0)
        assertTrue(prefixNear < exactFar)
        val exact = PoiSearch.nameScore("Pike Place", "pike place", 1000.0, 1.0)
        val prefix = PoiSearch.nameScore("Pike Place NE", "pike place", 1000.0, 1.0)
        assertTrue(exact < prefix)
    }

    @Test fun routeCorridorKeepsPlacesBesideTheRouteInRouteOrder() {
        // Portland to Salem, roughly along I-5.
        val route = listOf(LatLon(45.52, -122.68), LatLon(45.30, -122.77), LatLon(44.94, -123.03))
        val c = RouteCorridor(route)
        val wilsonville = assertNotNull(c.along(LatLon(45.30, -122.772)))
        val salem = assertNotNull(c.along(LatLon(44.941, -123.03)))
        assertTrue(wilsonville < salem)
        assertNull(c.along(LatLon(45.52, -121.0)))   // Mount Hood: far off the route
        assertNull(c.along(LatLon(45.30, -122.60)))  // 13 km east of Wilsonville
    }
}

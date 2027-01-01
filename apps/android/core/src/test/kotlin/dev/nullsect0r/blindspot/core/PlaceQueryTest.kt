package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.search.PlaceQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** "Franklin, North Carolina" found a Franklin Street POI at UNC, not the town (Ari, v0.1.26). */
class PlaceQueryTest {
    @Test fun cityAndState() {
        val fr = PlaceQuery.cityState("Franklin, North Carolina")!!
        assertEquals("Franklin", fr.place); assertEquals("North Carolina", fr.state); assertEquals("NC", fr.code)
        assertEquals("NC", PlaceQuery.cityState("Franklin, NC")?.code)
        assertEquals("NC", PlaceQuery.cityState("franklin, n.c.")?.code ?: PlaceQuery.cityState("franklin, nc")?.code)
        assertEquals("OR", PlaceQuery.cityState("Salem Oregon")?.code)
        assertEquals("ME", PlaceQuery.cityState("Portland, Maine, USA")?.code)
        assertEquals("WV", PlaceQuery.cityState("Charleston West Virginia")?.code)
        assertEquals("Charleston", PlaceQuery.cityState("Charleston West Virginia")?.place)
        assertEquals(true, PlaceQuery.cityState("Franklin, North Carolina")!!.matchesPack("north-carolina", "North Carolina"))
        assertEquals(false, PlaceQuery.cityState("Franklin, North Carolina")!!.matchesPack("south-carolina", "South Carolina"))
    }

    @Test fun notAState() {
        assertNull(PlaceQuery.cityState("Franklin Street"))
        assertNull(PlaceQuery.cityState("1234 Main St NE"))      // NE without a comma is a direction, not Nebraska
        assertNull(PlaceQuery.cityState("North Carolina"))       // the state alone: a normal search
        assertNull(PlaceQuery.cityState("Powell's City of Books"))
        assertNull(PlaceQuery.cityState("Pizza, near me"))
    }

    private data class P(val name: String, val kind: String, val rank: Int, val pack: String)

    @Test fun theTownComesFirst() {
        // What North Carolina's pack (build 2026-12-13) holds for "franklin", plus a Franklin in another state.
        val cands = listOf(
            P("Franklinville", "village", 49, "north-carolina"),
            P("Franklin", "hamlet", 20, "north-carolina"),
            P("Franklin", "city", 80, "tennessee"),
            P("Franklin", "town", 70, "north-carolina"),
            P("Franklin Village", "suburb", 30, "north-carolina"),
        )
        val cs = PlaceQuery.cityState("Franklin, North Carolina")!!
        val ordered = PlaceQuery.order(cands, { it.name }, { it.rank }, { cs.matchesPack(it.pack, "") }, cs.place)
        assertEquals(P("Franklin", "town", 70, "north-carolina"), ordered.first())
        assertEquals(P("Franklin", "hamlet", 20, "north-carolina"), ordered[1])
        assertEquals("tennessee", ordered.last().pack)
    }
}

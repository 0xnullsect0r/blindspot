package dev.nullsect0r.blindspot.search

import dev.nullsect0r.blindspot.core.geo.LatLon
import kotlin.test.Test
import kotlin.test.assertEquals

/** PLAN §10 #20: the map flies to a zoom that suits the result (FlockHopper: state 7, city 11, ZIP 13, else 15). */
class FlyToZoomTest {
    private fun zoom(kind: ResultKind) = SearchResult("x", null, LatLon(45.5, -122.6), kind).zoom

    @Test fun byKind() {
        assertEquals(7.0, zoom(ResultKind.STATE))
        assertEquals(11.0, zoom(ResultKind.CITY))
        assertEquals(13.0, zoom(ResultKind.ZIP))
        assertEquals(13.0, zoom(ResultKind.PLACE))
        for (k in listOf(ResultKind.ADDRESS, ResultKind.STREET, ResultKind.POI, ResultKind.COORDINATE, ResultKind.SAVED)) {
            assertEquals(15.0, zoom(k), k.name)
        }
    }
}

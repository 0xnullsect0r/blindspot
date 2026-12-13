package dev.nullsect0r.blindspot.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SearchQueryTest {
    @Test fun wordsArePrefixesJoinedWithAnd() =
        assertEquals("\"main\"* AND \"street\"*", SearchQuery.ftsQuery("Main street"))

    @Test fun directionsExpand() =
        assertEquals("\"1600\"* AND (\"sw\"* OR \"southwest\"*) AND \"4th\"*", SearchQuery.ftsQuery("1600 SW 4th"))

    @Test fun possessivesFindTheBareWord() {
        assertEquals("(\"powells\"* OR \"powell\"*)", SearchQuery.ftsQuery("Powells"))
        assertEquals("(\"powells\"* OR \"powell\"*)", SearchQuery.ftsQuery("Powell's"))
        assertEquals("\"glass\"*", SearchQuery.ftsQuery("glass"))
    }

    @Test fun nothingToSearch() = assertNull(SearchQuery.ftsQuery("  ,; "))
}

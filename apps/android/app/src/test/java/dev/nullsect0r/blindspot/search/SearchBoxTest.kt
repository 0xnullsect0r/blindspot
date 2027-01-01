package dev.nullsect0r.blindspot.search

import dev.nullsect0r.blindspot.ui.home.SearchBox
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * v0.1.26 crashed "sometimes" on "Franklin, North Carolina" + Search: the search for the typed text kept running
 * after the first result was chosen and refilled the list for an empty box. These pin the fixed behaviour.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchBoxTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)

    @Test fun aChoiceDropsTheSearchInFlight() = scope.runTest0 {
        val box = SearchBox(scope, dispatcher) { q -> listOf("$q result") }
        box.onQuery("Franklin, North Carolina")
        advanceTimeBy(100)       // typed, still inside the debounce
        box.clear()              // Search pressed: the first result was chosen
        advanceUntilIdle()
        assertEquals(emptyList(), box.results.value)
        assertEquals("", box.query.value)
        assertFalse(box.searching.value)
    }

    @Test fun onlyTheLatestQueryLands() = scope.runTest0 {
        val box = SearchBox(scope, dispatcher, debounceMs = 0) { q -> listOf(q) }
        box.onQuery("Franklin")
        runCurrent()
        box.onQuery("Franklin, North Carolina")
        advanceUntilIdle()
        assertEquals(listOf("Franklin, North Carolina"), box.results.value)
    }

    @Test fun aFailingSearchIsNoResultsNotACrash() = scope.runTest0 {
        val box = SearchBox<String>(scope, dispatcher, debounceMs = 0) { error("damaged pack") }
        box.onQuery("Franklin, North Carolina")
        advanceUntilIdle()
        assertEquals(emptyList(), box.results.value)
    }

    private fun TestScope.runTest0(body: TestScope.() -> Unit) { body(); advanceUntilIdle() }
}

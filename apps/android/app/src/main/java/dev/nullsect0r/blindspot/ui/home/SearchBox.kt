package dev.nullsect0r.blindspot.ui.home

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The search box's state: what's typed, the results for it, and whether a search runs. Each keystroke starts a
 * search after [debounceMs]; a cancelled one may still finish on its worker thread, so results are applied only
 * when they are for what's in the box, and [clear] (a result was chosen) drops the search in flight. In v0.1.26 a
 * stale search refilled the list after a choice ("Franklin, North Carolina" + Search, a crash report).
 */
class SearchBox<R>(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val debounceMs: Long = 180,
    private val search: (String) -> List<R>,
) {
    val query = MutableStateFlow("")
    val results = MutableStateFlow<List<R>>(emptyList())
    val searching = MutableStateFlow(false)
    private var job: Job? = null

    fun onQuery(q: String) {
        query.value = q
        job?.cancel()
        if (q.isBlank()) { results.value = emptyList(); searching.value = false; return }
        job = scope.launch {
            delay(debounceMs)
            searching.value = true
            val found = withContext(io) { runCatching { search(q) }.getOrDefault(emptyList()) }
            if (query.value == q) { results.value = found; searching.value = false }
        }
    }

    /** A result was picked (or the box emptied): no search may refill the list afterwards. */
    fun clear() {
        job?.cancel()
        query.value = ""
        results.value = emptyList()
        searching.value = false
    }
}

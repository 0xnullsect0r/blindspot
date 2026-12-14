package dev.nullsect0r.blindspot

import dev.nullsect0r.blindspot.data.Http
import dev.nullsect0r.blindspot.packs.PackStore

/**
 * What navkit's background workers ([dev.nullsect0r.blindspot.packs.PackWorker],
 * [dev.nullsect0r.blindspot.packs.DeltaWorker]) need from the app. The app's `Application` implements it;
 * the workers find it through `applicationContext`. docs/spec/library.md.
 */
interface NavkitHost {
    val navkitPacks: PackStore
    val navkitHttp: Http
    /** Base URL of the pack server (docs/spec/packs.md), with or without the trailing slash. */
    val navkitPackServer: String
    /** Small icon for the download notification. */
    val navkitNotificationIcon: Int
    /** A pack was installed: routing, search and cameras reload. */
    fun onPacksChanged()
    /** The camera refresh ran; [changed] is true when a delta file was replaced. */
    suspend fun onCameraDeltasFetched(changed: Boolean)
}

package dev.nullsect0r.blindspot.cameras

import dev.nullsect0r.blindspot.R
import android.content.Context
import dev.nullsect0r.blindspot.core.feed.CameraFeed
import dev.nullsect0r.blindspot.core.feed.Merge
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.data.Db
import dev.nullsect0r.blindspot.data.UserCamera
import dev.nullsect0r.blindspot.packs.PackStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.zip.GZIPInputStream

/** Every camera the phone knows: packs + deltas (OSM/DeFlock, Ghost Kit) + imported feeds + the user's marks, merged. */
data class CameraSet(
    val cameras: List<Camera>,
    val zones: ZoneSettings,
    val index: CameraIndex,
    val loadedAt: Long,
    val feedSkipped: Int = 0,
) {
    val byId: Map<String, Camera> by lazy { cameras.flatMap { c -> c.ids.map { it to c } }.toMap() }
    val brands: List<String> by lazy { cameras.mapNotNull { it.brand }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val operators: List<String> by lazy { cameras.mapNotNull { it.operator }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
}

class CameraRepo(private val ctx: Context, private val packs: PackStore, private val db: Db, private val scope: CoroutineScope) {
    private val _set = MutableStateFlow(CameraSet(emptyList(), ZoneSettings(), CameraIndex(emptyList(), ZoneSettings()), 0))
    val set: StateFlow<CameraSet> = _set
    private val lock = Mutex()
    private var zones = ZoneSettings()
    val feedsDir = File(ctx.filesDir, "feeds").apply { mkdirs() }

    /** The camera index once the first load has finished (planning must never see an empty set by accident). */
    suspend fun loadedIndex(): CameraIndex = set.first { it.loadedAt > 0 }.index

    fun setZones(z: ZoneSettings) {
        if (z == zones) return
        zones = z
        scope.launch(Dispatchers.Default) { lock.withLock { val s = _set.value; _set.value = s.copy(zones = z, index = CameraIndex(s.cameras, z)) } }
    }

    fun reload() {
        scope.launch(Dispatchers.IO) { lock.withLock { _set.value = load() } }
    }

    suspend fun reloadNow() = lock.withLock { _set.value = load() }

    private suspend fun load(): CameraSet {
        val osm = ArrayList<Camera>()
        val other = ArrayList<Camera>()
        var skipped = 0
        for (m in packs.installed.value) {
            val f = packs.file(m.region, "cameras.geojson.gz")
            if (!f.exists()) continue
            runCatching {
                val r = CameraFeed.parse(GZIPInputStream(f.inputStream()).use { it.readBytes().decodeToString() })
                skipped += r.skipped
                var cams = r.cameras
                val delta = packs.file(m.region, "cameras-${m.region}.delta.json.gz")
                if (delta.exists()) runCatching {
                    val d = CameraFeed.parseDelta(GZIPInputStream(delta.inputStream()).use { it.readBytes().decodeToString() })
                    if (d.baseBuild == null || d.baseBuild == m.build) cams = CameraFeed.apply(cams, d)
                }
                // A pack's cameras are already merged by the pipeline (OSM + Ghost Kit); keep their sources.
                cams.forEach { if (it.source == CameraSource.OSM) osm += it else other += it }
            }
        }
        // Neighbouring packs overlap at the borders: drop exact duplicates by id.
        val dedupOsm = osm.distinctBy { it.id }
        for (f in feedsDir.listFiles().orEmpty()) runCatching {
            val r = CameraFeed.parse(f.readText()); skipped += r.skipped; other += r.cameras
        }
        // Ghost Kit's confirmed fixed pins (on-device link; empty when Ghost Kit isn't there), source ghostkit.
        other += dev.nullsect0r.blindspot.ghostkit.GhostKitLink.fixed.value
        val user = db.cameras().userCamerasNow().map { it.toCamera() }
        val merged = Merge.merge(dedupOsm, other.distinctBy { it.id }, user)
        return CameraSet(merged, zones, CameraIndex(merged, zones), System.currentTimeMillis(), skipped)
    }

    /** Imports a feed file (Ghost Kit or anyone's) into the app; returns how many cameras it had. */
    fun importFeed(name: String, text: String): Int {
        val r = CameraFeed.parse(text)
        require(r.cameras.isNotEmpty()) { ctx.getString(R.string.cameras_import_empty) }
        File(feedsDir, name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60) + ".geojson").writeText(text)
        reload()
        return r.cameras.size
    }

    fun nearest(p: LatLon, radiusM: Double = 60.0): Camera? =
        set.value.index.camerasNear(p, radiusM).minByOrNull { Geo.distance(it.pos, p) }
}

fun UserCamera.toCamera() = Camera(
    id = id, pos = LatLon(lat, lon),
    directions = directions.split(';').mapNotNull { it.trim().toDoubleOrNull() },
    brand = brand, operator = operator, source = CameraSource.USER, confidence = 1.0, verified = true,
)

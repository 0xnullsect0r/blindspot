package dev.nullsect0r.blindspot.packs

import android.content.Context
import android.util.Base64
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.geo.LatLon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

@Serializable
data class RegionInfo(val id: String, val name: String, val bbox: List<Double>, val size: Long? = null, val cameras: Int? = null, val build: String? = null) {
    val box get() = BBox(bbox[0], bbox[1], bbox[2], bbox[3])
    fun contains(p: LatLon) = box.contains(p)
}

@Serializable
data class RegionList(val schema: String? = null, val build: String? = null, val regions: List<RegionInfo> = emptyList())

@Serializable
data class PackFile(val size: Long, val sha256: String)

@Serializable
data class Manifest(
    val schema: String,
    val region: String,
    val name: String,
    val build: String,
    val osm_timestamp: String? = null,
    val bbox: List<Double>,
    val valhalla_build: String? = null,
    val cameras: Int? = null,
    val files: Map<String, PackFile>,
) {
    val box get() = BBox(bbox[0], bbox[1], bbox[2], bbox[3])
    val totalSize get() = files.values.sumOf { it.size }
    /** Built from its own data (`valhalla_build` = `<build>-<region>`, docs/spec/packs.md), e.g. Alaska,
     *  Hawaii, Puerto Rico: never combined with another pack, so never "mixed" with one either. */
    val standalone get() = valhalla_build?.endsWith("-$region") == true
}

@Serializable
data class RegionStatus(val cameras: Int? = null, val cameras_updated: String? = null, val build: String? = null)

class PackException(msg: String) : Exception(msg)

/**
 * Region packs on disk (docs/spec/packs.md): `<external files>/packs/<region>/` holds the verified
 * manifest and the pack's files; Valhalla tiles from every pack live in one tile tree so packs of
 * one build route across borders. No storage permission needed.
 */
class PackStore(private val ctx: Context) {
    val json = Json { ignoreUnknownKeys = true }
    val root: File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "packs").apply { mkdirs() }
    val tilesDir: File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "valhalla/tiles").apply { mkdirs() }
    val zipDb: File get() = File(root, "us/zip.sqlite")

    private val _installed = MutableStateFlow(scan())
    val installed: StateFlow<List<Manifest>> = _installed

    fun dir(region: String) = File(root, region)
    fun file(region: String, name: String) = File(dir(region), name)

    /** The bundled list of states (names and outlines), so the app knows regions before it is ever online. */
    val bundledRegions: List<RegionInfo> by lazy {
        json.decodeFromString<RegionList>(ctx.assets.open("regions.json").use { it.readBytes().decodeToString() }).regions
    }

    fun regionAt(p: LatLon): RegionInfo? = bundledRegions.filter { it.contains(p) }.minByOrNull { (it.bbox[2] - it.bbox[0]) * (it.bbox[3] - it.bbox[1]) }

    fun installedAt(p: LatLon): Manifest? = installed.value.firstOrNull { it.box.contains(p) }

    fun refresh() { _installed.value = scan() }

    private fun scan(): List<Manifest> = (root.listFiles() ?: emptyArray()).mapNotNull { d ->
        val m = File(d, "manifest.json").takeIf { File(d, ".installed").exists() } ?: return@mapNotNull null
        runCatching { json.decodeFromString<Manifest>(m.readText()) }.getOrNull()
    }.sortedBy { it.name }

    /** Builds in use; more than one means cross-state routes may fail (the UI offers Update all). */
    fun mixedBuilds(): Boolean = mixedBuilds(installed.value)

    fun status(region: String): RegionStatus? = file(region, "status.json").takeIf { it.exists() }?.let { runCatching { json.decodeFromString<RegionStatus>(it.readText()) }.getOrNull() }

    /** Removes a pack and any tiles no other installed pack uses. */
    fun delete(region: String) {
        val mine = tileList(region)
        File(dir(region), ".installed").delete()
        val others = installed.value.filter { it.region != region }.flatMap { tileList(it.region) }.toHashSet()
        for (t in mine) if (t !in others) File(tilesDir, t).delete()
        dir(region).deleteRecursively()
        refresh()
    }

    fun tileList(region: String): List<String> = file(region, "tiles.txt").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()

    fun usedBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() } + tilesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        /** More than one shared (US-wide) build among [packs]. Standalone packs don't count: they share no
         *  roads with any other pack, and Update all couldn't make them match. */
        fun mixedBuilds(packs: List<Manifest>): Boolean =
            packs.filterNot { it.standalone }.map { it.valhalla_build ?: it.build }.toSet().size > 1

        /** The pipeline's Ed25519 public key (pipeline/keys/pack-key.pub), pinned in the app. */
        fun publicKey(ctx: Context): ByteArray = Base64.decode(ctx.assets.open("pack-key.pub").use { it.readBytes() }.decodeToString().trim(), Base64.DEFAULT)

        fun verifySignature(key: ByteArray, message: ByteArray, signatureB64: String): Boolean = runCatching {
            val sig = Base64.decode(signatureB64.trim(), Base64.DEFAULT)
            val v = Ed25519Signer()
            v.init(false, Ed25519PublicKeyParameters(key, 0))
            v.update(message, 0, message.size)
            v.verifySignature(sig)
        }.getOrDefault(false)

        fun sha256(f: File): String = f.inputStream().use { sha256(it) }

        fun sha256(input: InputStream): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(1 shl 16)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

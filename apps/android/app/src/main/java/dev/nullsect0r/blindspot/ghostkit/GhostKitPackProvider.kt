package dev.nullsect0r.blindspot.ghostkit

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.packs.Manifest
import dev.nullsect0r.blindspot.packs.PackStore
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.FileNotFoundException

/**
 * Blindspot's downloaded region packs, shared read-only with Ghost Kit so it doesn't download the same map twice
 * (ghost-kit docs/spec/app-link.md §5). Guarded by Ghost Kit's signature permission (manifest and checked again here),
 * so only an app signed with the same key gets in. Ghost Kit re-checks the manifest signature with its own pinned key
 * and every file's sha256, so this is a cache for it, not a trust root. On the phone only, no network.
 */
object SharedPacks {
    const val AUTHORITY = "dev.nullsect0r.blindspot.packs"
    const val SCHEMA = "blindspot-shared-packs/1"
    private val SAFE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

    /** The manifest's files that are on disk, the right size, and verified when downloaded (`<name>.ok`). */
    fun verifiedFiles(store: PackStore, m: Manifest): Map<String, File> = m.files.mapNotNull { (name, pf) ->
        if (!SAFE_NAME.matches(name) || name.contains("..") || name.endsWith(".part")) return@mapNotNull null
        val f = store.file(m.region, name)
        val ok = store.file(m.region, "$name.ok")
        if (f.isFile && f.length() == pf.size && ok.isFile && ok.readText().trim() == pf.sha256) name to f else null
    }.toMap()

    /** The `packs` answer: every installed pack with its exact manifest text, signature (if kept) and shared files. */
    fun listing(store: PackStore): String = buildJsonObject {
        put("schema", SCHEMA)
        putJsonArray("packs") {
            for (m in store.installed.value) {
                val manifest = store.file(m.region, "manifest.json").takeIf { it.isFile } ?: continue
                val files = verifiedFiles(store, m)
                add(buildJsonObject {
                    put("region", m.region)
                    put("build", m.build)
                    put("manifest", manifest.readText())
                    store.file(m.region, "manifest.json.sig").takeIf { it.isFile }?.let { put("signature", it.readText().trim()) }
                    putJsonObject("files") {
                        for (name in files.keys.sorted()) putJsonObject(name) { put("size", m.files[name]!!.size); put("sha256", m.files[name]!!.sha256) }
                    }
                })
            }
        }
    }.toString()

    /** `content://…packs/<region>/<file>` → the file, only if it is one of that installed pack's shared files. */
    fun resolve(store: PackStore, uri: Uri): File? {
        val seg = uri.pathSegments
        if (uri.authority != AUTHORITY || seg.size != 2) return null
        val (region, name) = seg
        val m = store.installed.value.firstOrNull { it.region == region } ?: return null
        return verifiedFiles(store, m)[name]
    }
}

class GhostKitPackProvider : ContentProvider() {
    override fun onCreate() = true

    private fun ctx(): Context = context ?: throw IllegalStateException("no context")

    /** The app's store once it is up, else a fresh one on the same directory. */
    private fun store(): PackStore = (ctx().applicationContext as? App)?.let { runCatching { it.graph.packs }.getOrNull() } ?: PackStore(ctx())

    /** The manifest already restricts the provider to holders of the permission; check again, the call is cheap. */
    private fun enforce() {
        if (ctx().checkCallingOrSelfPermission(GhostKitLink.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("requires ${GhostKitLink.PERMISSION}")
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        enforce()
        if (method != "packs") return null
        val s = store().apply { refresh() }
        return Bundle().apply { putString("packs", SharedPacks.listing(s)) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        enforce()
        if (mode != "r") throw SecurityException("read-only")
        val f = SharedPacks.resolve(store().apply { refresh() }, uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "application/octet-stream"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

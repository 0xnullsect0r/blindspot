package dev.nullsect0r.blindspot.packs

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.nullsect0r.blindspot.NavkitHost
import dev.nullsect0r.blindspot.navkit.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Downloads and installs one region pack (docs/spec/packs.md): the signed manifest first, then
 * every file with HTTP Range resume into `.part` files (so a killed app or a lost connection
 * carries on where it stopped), each checked against the manifest's size and SHA-256, then the
 * Valhalla tiles unpacked into the shared tile tree. A tampered file or manifest is rejected.
 */
class PackWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val host get() = applicationContext as NavkitHost
    private val region get() = inputData.getString(KEY_REGION)!!

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, 0, "Starting")

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val g = host
        val store = g.navkitPacks
        val base = g.navkitPackServer.trimEnd('/') + "/"
        val dir = store.dir(region).apply { mkdirs() }
        try {
            setForeground(foreground(0, 0, applicationContext.getString(R.string.packs_checking)))
            val manifestBytes = g.navkitHttp.get(base + "$region/manifest.json")
            val sig = g.navkitHttp.get(base + "$region/manifest.json.sig").decodeToString()
            if (!PackStore.verifySignature(PackStore.publicKey(applicationContext), manifestBytes, sig)) throw PackException(applicationContext.getString(R.string.packs_bad_signature))
            val manifest = store.json.decodeFromString<Manifest>(manifestBytes.decodeToString())
            if (manifest.region != region) throw PackException(applicationContext.getString(R.string.packs_wrong_region))
            // A new build replaces the old one: forget files from another build.
            val old = File(dir, "manifest.json").takeIf { it.exists() }?.let { runCatching { store.json.decodeFromString<Manifest>(it.readText()) }.getOrNull() }
            if (old != null && old.build != manifest.build) File(dir, ".installed").delete()

            val total = manifest.totalSize
            var done = 0L
            // zip.sqlite is shared by every pack.
            val files = manifest.files.entries.sortedBy { it.value.size }
            for ((name, pf) in files) {
                ensureActive()
                val target = File(dir, name)
                if (target.exists() && target.length() == pf.size && File(dir, "$name.ok").readTextOrNull() == pf.sha256) { done += pf.size; continue }
                val part = File(dir, "$name.part")
                g.navkitHttp.download(base + "$region/$name", part, pf.size) { got ->
                    setProgressAsync(workDataOf(KEY_DONE to done + got, KEY_TOTAL to total, KEY_FILE to name))
                    notifyProgress(done + got, total, name)
                }
                setForeground(foreground(done + pf.size, total, applicationContext.getString(R.string.packs_verifying, name)))
                if (part.length() != pf.size || PackStore.sha256(part) != pf.sha256) {
                    part.delete()
                    throw PackException(applicationContext.getString(R.string.packs_integrity_failed, name))
                }
                target.delete(); part.renameTo(target)
                File(dir, "$name.ok").writeText(pf.sha256)
                done += pf.size
            }
            // Shared ZIP table (optional on the server).
            runCatching {
                val zip = store.zipDb
                if (!zip.exists()) { zip.parentFile?.mkdirs(); g.navkitHttp.download(base + "us/zip.sqlite", File(zip.path + ".part"), null) {}; File(zip.path + ".part").renameTo(zip) }
            }
            // Unpack the Valhalla tiles.
            val tar = File(dir, "valhalla.tar")
            if (tar.exists()) {
                setForeground(foreground(total, total, applicationContext.getString(R.string.packs_unpacking)))
                val list = ArrayList<String>()
                tar.inputStream().buffered(1 shl 16).use { Tar.extract(it, store.tilesDir) { list += it } }
                File(dir, "tiles.txt").writeText(list.joinToString("\n"))
                tar.delete()
                File(dir, "valhalla.tar.ok").delete()
            }
            // The signature too, so Ghost Kit can check this manifest with its own key (ghost-kit app-link.md §5).
            File(dir, "manifest.json.sig").writeText(sig)
            File(dir, "manifest.json").writeBytes(manifestBytes)
            File(dir, ".installed").writeText(manifest.build)
            store.refresh()
            g.onPacksChanged()
            runCatching { g.navkitHttp.get(base + "$region/status.json").let { File(dir, "status.json").writeBytes(it) } }
            DeltaWorker.runNow(applicationContext)
            Result.success()
        } catch (e: PackException) {
            Result.failure(workDataOf(KEY_ERROR to e.message))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (runAttemptCount < 5) Result.retry() else Result.failure(workDataOf(KEY_ERROR to applicationContext.getString(R.string.packs_download_failed, e.message ?: e.javaClass.simpleName)))
        }
    }

    private fun File.readTextOrNull() = takeIf { it.exists() }?.readText()

    private fun notifyProgress(done: Long, total: Long, name: String) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, notification(done, total, applicationContext.getString(R.string.packs_downloading)).build())
    }

    private fun notification(done: Long, total: Long, what: String): NotificationCompat.Builder {
        ensureChannel(applicationContext)
        val name = inputData.getString(KEY_NAME) ?: host.navkitPacks.bundledRegions.firstOrNull { it.id == region }?.name ?: region
        val pct = if (total > 0) (done * 100 / total).toInt() else 0
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(host.navkitNotificationIcon)
            .setContentTitle("$name · $what")
            .setContentText(if (total > 0) applicationContext.getString(R.string.packs_progress_mb, mb(done), mb(total)) else "")
            .setProgress(100, pct, total <= 0)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .addAction(0, applicationContext.getString(R.string.packs_pause), WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
    }

    private fun foreground(done: Long, total: Long, what: String): ForegroundInfo {
        val n = notification(done, total, what).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(NOTIF_ID, n)
    }

    companion object {
        const val KEY_REGION = "region"
        const val KEY_NAME = "name"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_FILE = "file"
        const val KEY_ERROR = "error"
        const val CHANNEL = "downloads"
        private const val NOTIF_ID = 41

        fun mb(b: Long) = "%.0f".format(b / 1_000_000.0)

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW))
        }

        fun tag(region: String) = "pack:$region"

        fun start(ctx: Context, region: String, wifiOnly: Boolean = false, name: String? = null) {
            val req = OneTimeWorkRequestBuilder<PackWorker>()
                .setInputData(workDataOf(KEY_REGION to region, KEY_NAME to name))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).setRequiresStorageNotLow(true).build())
                .addTag(tag(region)).addTag("pack")
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(tag(region), ExistingWorkPolicy.KEEP, req)
        }

        fun pause(ctx: Context, region: String) = WorkManager.getInstance(ctx).cancelUniqueWork(tag(region))
    }
}

/** A minimal POSIX/ustar tar reader (Valhalla's tile tar is plain ustar). */
object Tar {
    fun extract(input: InputStream, into: File, onFile: (String) -> Unit) {
        val header = ByteArray(512)
        val canonicalRoot = into.canonicalPath
        var longName: String? = null
        while (true) {
            if (!readFully(input, header)) break
            if (header.all { it.toInt() == 0 }) break
            var name = longName ?: cstr(header, 0, 100)
            longName = null
            val prefix = cstr(header, 345, 155)
            if (prefix.isNotEmpty()) name = "$prefix/$name"
            val size = cstr(header, 124, 12).trim().ifEmpty { "0" }.toLong(8)
            val type = header[156].toInt().toChar()
            val padded = (size + 511) / 512 * 512
            when (type) {
                'L' -> { val b = ByteArray(padded.toInt()); readFully(input, b); longName = String(b, 0, size.toInt()).trimEnd('\u0000') }
                '0', '\u0000' -> {
                    val clean = name.trimStart('.', '/')
                    val out = File(into, clean)
                    if (!out.canonicalPath.startsWith(canonicalRoot)) throw PackException("Unsafe path in the tile archive")
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { copy(input, it, size) }
                    skip(input, padded - size)
                    if (clean.endsWith(".gph") || clean.endsWith(".gph.gz")) onFile(clean)
                }
                else -> skip(input, padded)
            }
        }
    }

    private fun cstr(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end].toInt() != 0) end++
        return String(b, off, end - off, Charsets.US_ASCII)
    }

    private fun readFully(i: InputStream, b: ByteArray): Boolean {
        var n = 0
        while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) return n > 0 && false; n += r }
        return true
    }

    private fun copy(i: InputStream, o: java.io.OutputStream, size: Long) {
        val buf = ByteArray(1 shl 16); var left = size
        while (left > 0) { val r = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (r < 0) throw PackException("The tile archive is truncated"); o.write(buf, 0, r); left -= r }
    }

    private fun skip(i: InputStream, n: Long) { var left = n; while (left > 0) { val s = i.skip(left); if (s <= 0) { if (i.read() < 0) return; left-- } else left -= s } }
}

package dev.nullsect0r.blindspot.packs

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.nullsect0r.blindspot.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Camera refresh (PLAN §5): fetches each installed region's small delta and status file when the
 * app opens and every N hours (default 6, mobile data allowed: the files are a few KB). Then the
 * camera set reloads and watched areas are checked for added or removed cameras.
 */
class DeltaWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val g = (applicationContext as App).graph
        val base = g.settings.now.packServer.trimEnd('/') + "/"
        var changed = false
        var failed = false
        for (m in g.packs.installed.value) {
            val dir = g.packs.dir(m.region)
            val name = "cameras-${m.region}.delta.json.gz"
            val etagFile = File(dir, "$name.etag")
            try {
                val res = g.http.getIfChanged(base + "${m.region}/$name", etagFile.takeIf { it.exists() }?.readText())
                if (res != null) {
                    File(dir, "$name.part").writeBytes(res.first)
                    File(dir, "$name.part").renameTo(File(dir, name))
                    res.second?.let { etagFile.writeText(it) }
                    changed = true
                }
                runCatching { File(dir, "status.json").writeBytes(g.http.get(base + "${m.region}/status.json")) }
            } catch (e: Exception) {
                failed = true
            }
        }
        if (changed) g.cameras.reload()
        g.watched.check()
        g.lastRefresh.value = System.currentTimeMillis()
        if (failed && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        fun schedule(ctx: Context, hours: Int, mobile: Boolean) {
            val req = PeriodicWorkRequestBuilder<DeltaWorker>(hours.toLong().coerceAtLeast(1), TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (mobile) NetworkType.CONNECTED else NetworkType.UNMETERED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("delta", ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun runNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<DeltaWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("delta-now", ExistingWorkPolicy.REPLACE, req)
        }
    }
}

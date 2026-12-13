package dev.nullsect0r.blindspot

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A local crash log, never uploaded; Settings → About can export it (docs/spec/states.md). */
object CrashLog {
    fun file(ctx: Context) = File(ctx.filesDir, "crash.log")

    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                val f = file(ctx)
                if (f.length() > 256_000) f.writeText("")
                f.appendText("=== ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())} ${BuildConfig.VERSION_NAME} (${BuildConfig.STORE}) thread ${t.name}\n$sw\n")
                File(ctx.filesDir, "crashed").writeText("1")
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** True once after a crash, so the next launch can show the recoverable screen. */
    fun consumeCrashed(ctx: Context): Boolean = File(ctx.filesDir, "crashed").let { f -> f.exists().also { if (it) f.delete() } }
}

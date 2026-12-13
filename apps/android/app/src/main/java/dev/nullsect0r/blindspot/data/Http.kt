package dev.nullsect0r.blindspot.data

import dev.nullsect0r.blindspot.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The app's only network client: pack server downloads, camera deltas, update checks and (when
 * the user edits) OSM. A generic User-Agent, no cookies, no identifiers, never the location.
 */
class Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", "Blindspot-Android/${BuildConfig.VERSION_NAME}").build()) }
        .build()

    fun get(url: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val rb = Request.Builder().url(url)
        headers.forEach { (k, v) -> rb.header(k, v) }
        client.newCall(rb.build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} for ${url.substringAfterLast('/')}")
            return r.body!!.bytes()
        }
    }

    /** GET with If-None-Match; null when unchanged (304). Returns body and the new ETag. */
    fun getIfChanged(url: String, etag: String?): Pair<ByteArray, String?>? {
        val rb = Request.Builder().url(url)
        if (etag != null) rb.header("If-None-Match", etag)
        client.newCall(rb.build()).execute().use { r ->
            if (r.code == 304) return null
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body!!.bytes() to r.header("ETag")
        }
    }

    /** Downloads into [part], resuming from its current length with a Range request. */
    fun download(url: String, part: File, expected: Long?, progress: (Long) -> Unit) {
        var have = if (part.exists()) part.length() else 0L
        if (expected != null && have > expected) { part.delete(); have = 0 }
        if (expected != null && have == expected) return
        val rb = Request.Builder().url(url)
        if (have > 0) rb.header("Range", "bytes=$have-")
        client.newCall(rb.build()).execute().use { r ->
            if (r.code == 416) { part.delete(); throw IOException("Range not satisfiable; restarting") }
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} for ${url.substringAfterLast('/')}")
            val append = r.code == 206 && have > 0
            if (!append) have = 0
            FileOutputStream(part, append).use { out ->
                val src = r.body!!.byteStream()
                val buf = ByteArray(1 shl 16)
                var got = have; var last = 0L
                while (true) {
                    val n = src.read(buf); if (n < 0) break
                    out.write(buf, 0, n); got += n
                    if (got - last > 512 * 1024) { progress(got); last = got }
                }
                progress(got)
            }
        }
    }
}

package dev.nullsect0r.blindspot.osm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.BuildConfig
import dev.nullsect0r.blindspot.data.OsmEdit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * OpenStreetMap editing (PLAN §10 #53): OAuth 2 with PKCE in the browser (no GMS, no embedded
 * web view), then add / fix / delete ALPR nodes with DeFlock-compatible tags in a changeset
 * commented "#deflock via Blindspot". Edits are queued while offline and uploaded by a worker.
 */
object Osm {
    val API get() = BuildConfig.OSM_API
    private val WEB get() = BuildConfig.OSM_WEB
    const val REDIRECT = "blindspot://osm-callback"
    val signedIn = MutableStateFlow(false)

    /** DeFlock's tagging for an ALPR. */
    fun tags(brand: String?, operator: String?, directions: List<Double>, mount: String? = null, zone: String? = "traffic"): Map<String, String> = buildMap {
        put("man_made", "surveillance")
        put("surveillance", "public")
        put("surveillance:type", "ALPR")
        zone?.let { put("surveillance:zone", it) }
        mount?.let { put("camera:mount", it) }
        put("camera:type", "fixed")
        if (directions.isNotEmpty()) put("camera:direction", directions.joinToString(";") { Math.round(it).toString() })
        brand?.takeIf { it.isNotBlank() }?.let { put("manufacturer", it); put("brand", it) }
        if (brand.equals("Flock Safety", true)) put("manufacturer:wikidata", "Q108485435")
        operator?.takeIf { it.isNotBlank() }?.let { put("operator", it) }
    }

    // ---- OAuth 2 + PKCE ----
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("osm", Context.MODE_PRIVATE)

    fun signIn(ctx: Context) {
        val verifier = Base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val state = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs(ctx).edit().putString("verifier", verifier).putString("state", state).apply()
        val uri = Uri.parse("$WEB/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", BuildConfig.OSM_CLIENT_ID)
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", "read_prefs write_api")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state).build()
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Called with the redirect (MainActivity). */
    fun onRedirect(ctx: Context, uri: Uri): Boolean {
        val g = (ctx.applicationContext as App).graph
        val code = uri.getQueryParameter("code") ?: return false
        if (uri.getQueryParameter("state") != prefs(ctx).getString("state", null)) return false
        val body = FormBody.Builder().add("grant_type", "authorization_code").add("code", code).add("redirect_uri", REDIRECT)
            .add("client_id", BuildConfig.OSM_CLIENT_ID).add("code_verifier", prefs(ctx).getString("verifier", "")!!).build()
        val res = g.http.client.newCall(Request.Builder().url("$WEB/oauth2/token").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Sign-in failed (${r.code})"); r.body!!.string()
        }
        val token = Json.parseToJsonElement(res).jsonObject["access_token"]!!.jsonPrimitive.content
        TokenStore.save(ctx, token)
        signedIn.value = true
        UploadWorker.run(ctx)
        return true
    }

    fun refreshState(ctx: Context) { signedIn.value = TokenStore.load(ctx) != null }

    fun signOut(ctx: Context) { TokenStore.clear(ctx); signedIn.value = false }

    // ---- API ----
    private fun req(ctx: Context, path: String) = Request.Builder().url("$API/api/0.6/$path").header("Authorization", "Bearer " + (TokenStore.load(ctx) ?: throw IOException("Not signed in")))
    private val XML = "text/xml".toMediaType()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;").replace(">", "&gt;")
    private fun tagXml(t: Map<String, String>) = t.entries.joinToString("") { "<tag k=\"${esc(it.key)}\" v=\"${esc(it.value)}\"/>" }

    /** A node as `GET /api/0.6/node/<id>` returns it. Tag keys and values are XML-decoded, so [tagXml] re-encodes them exactly. */
    data class NodeXml(val version: String, val lat: String, val lon: String, val tags: Map<String, String>)

    fun parseNode(xml: String): NodeXml {
        val head = Regex("""<node\b[^>]*>""").find(xml)!!.value
        fun attr(name: String) = Regex("""\b$name="([^"]*)"""").find(head)!!.groupValues[1]
        val tags = Regex("""<tag k="([^"]*)" v="([^"]*)"\s*/>""").findAll(xml).associate { unescape(it.groupValues[1]) to unescape(it.groupValues[2]) }
        return NodeXml(attr("version"), attr("lat"), attr("lon"), tags)
    }

    private fun unescape(s: String) = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""").replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            else -> String(Character.toChars(if (e.startsWith("#x")) e.drop(2).toInt(16) else e.drop(1).toInt()))
        }
    }

    fun upload(ctx: Context, e: OsmEdit): Long {
        val http = (ctx.applicationContext as App).graph.http.client
        fun call(r: Request): String = http.newCall(r).execute().use { if (!it.isSuccessful) throw IOException("OSM ${it.code}: ${it.body?.string()?.take(200)}"); it.body!!.string() }
        val tags: Map<String, String> = (Json.parseToJsonElement(e.tagsJson) as JsonObject).mapValues { it.value.jsonPrimitive.content }
        val cs = call(req(ctx, "changeset/create").put("<osm><changeset><tag k=\"created_by\" v=\"Blindspot ${BuildConfig.VERSION_NAME}\"/><tag k=\"comment\" v=\"${esc(commentFor(e.kind))}\"/><tag k=\"hashtags\" v=\"#deflock\"/></changeset></osm>".toRequestBody(XML)).build()).trim().toLong()
        try {
            when (e.kind) {
                "add" -> return call(req(ctx, "node/create").put("<osm><node changeset=\"$cs\" lat=\"${e.lat}\" lon=\"${e.lon}\">${tagXml(tags)}</node></osm>".toRequestBody(XML)).build()).trim().toLong().also { }
                "fix" -> {
                    val id = e.osmNodeId!!
                    val n = parseNode(call(req(ctx, "node/$id").get().build()))
                    call(req(ctx, "node/$id").put("<osm><node id=\"$id\" changeset=\"$cs\" version=\"${n.version}\" lat=\"${n.lat}\" lon=\"${n.lon}\">${tagXml(n.tags + tags)}</node></osm>".toRequestBody(XML)).build())
                    return id
                }
                "delete" -> {
                    val id = e.osmNodeId!!
                    val n = parseNode(call(req(ctx, "node/$id").get().build()))
                    call(req(ctx, "node/$id").delete("<osm><node id=\"$id\" changeset=\"$cs\" version=\"${n.version}\" lat=\"${n.lat}\" lon=\"${n.lon}\"/></osm>".toRequestBody(XML)).build())
                    return id
                }
                else -> error("Unknown edit ${e.kind}")
            }
        } finally {
            runCatching { call(req(ctx, "changeset/$cs/close").put(ByteArray(0).toRequestBody(XML)).build()) }
        }
    }

    private fun commentFor(kind: String) = when (kind) { "add" -> "Add ALPR camera"; "fix" -> "Update ALPR camera"; else -> "Remove ALPR camera" } + " #deflock via Blindspot"
}

/** Uploads queued edits when online and signed in. */
class UploadWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val g = (applicationContext as App).graph
        if (TokenStore.load(applicationContext) == null) return Result.success()
        var retry = false
        for (e in g.db.cameras().pendingEdits()) {
            g.db.cameras().updateEdit(e.copy(state = "uploading"))
            try {
                val node = Osm.upload(applicationContext, e)
                g.db.cameras().updateEdit(e.copy(state = "done", error = null, osmNodeId = node))
                e.userCameraId?.let { id -> g.db.cameras().userCamerasNow().firstOrNull { it.id == id }?.let { g.db.cameras().upsertUser(it.copy(osmState = "submitted", osmNodeId = node)) } }
            } catch (x: Exception) {
                g.db.cameras().updateEdit(e.copy(state = "failed", error = x.message?.take(160)))
                retry = x is IOException
            }
        }
        return if (retry && runAttemptCount < 5) Result.retry() else Result.success()
    }

    companion object {
        fun run(ctx: Context) = WorkManager.getInstance(ctx).enqueueUniqueWork("osm-upload", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<UploadWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
}

/** The OSM token, encrypted with a Keystore key (never in plain prefs). */
object TokenStore {
    private const val ALIAS = "blindspot-osm"
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "osm.token")
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(ctx: Context, t: String) { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key()); file(ctx).writeBytes(c.iv + c.doFinal(t.toByteArray())) }
    fun load(ctx: Context): String? = runCatching {
        val b = file(ctx).takeIf { it.exists() }?.readBytes() ?: return null
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12)))
        String(c.doFinal(b.copyOfRange(12, b.size)))
    }.getOrNull()
    fun clear(ctx: Context) { file(ctx).delete() }
}

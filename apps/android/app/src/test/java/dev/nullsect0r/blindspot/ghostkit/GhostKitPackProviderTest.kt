package dev.nullsect0r.blindspot.ghostkit

import android.app.Application
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import dev.nullsect0r.blindspot.packs.PackStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.FileNotFoundException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GhostKitPackProviderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var provider: GhostKitPackProvider

    @Before fun setUp() {
        PackStore(app).root.deleteRecursively()
        provider = Robolectric.setupContentProvider(GhostKitPackProvider::class.java, SharedPacks.AUTHORITY)
    }

    private fun grant() = shadowOf(app).grantPermissions(GhostKitLink.PERMISSION)
    private fun uri(path: String) = Uri.parse("content://${SharedPacks.AUTHORITY}/$path")
    private fun packs() = Json.parseToJsonElement(provider.call("packs", null, null)!!.getString("packs")!!).jsonObject

    /** A pack as Blindspot's PackWorker leaves it: manifest, signature, files and their `.ok` markers. */
    private fun install(region: String, verified: Map<String, String>, unverified: Map<String, String> = emptyMap(), sig: Boolean = true) {
        val store = PackStore(app)
        val dir = store.dir(region).apply { mkdirs() }
        val all = verified + unverified
        val files = all.entries.joinToString(",") { (n, body) -> """"$n":{"size":${body.length},"sha256":"${sha(body)}"}""" }
        dir.resolve("manifest.json").writeText("""{"schema":"blindspot-pack/1","region":"$region","name":"X","build":"2026-12-01","bbox":[0,0,1,1],"files":{$files}}""")
        if (sig) dir.resolve("manifest.json.sig").writeText("c2ln\n")
        for ((n, body) in all) dir.resolve(n).writeText(body)
        for ((n, body) in verified) dir.resolve("$n.ok").writeText(sha(body))
        dir.resolve(".installed").writeText("2026-12-01")
    }

    private fun sha(s: String) = PackStore.sha256(s.byteInputStream())

    @Test fun anUnprivilegedCallerIsRejected() {
        install("dc", mapOf("basemap.pmtiles" to "tiles"))
        assertFailsWith<SecurityException> { provider.call("packs", null, null) }
        assertFailsWith<SecurityException> { provider.openFile(uri("dc/basemap.pmtiles"), "r") }
    }

    @Test fun noPacksGiveAnEmptyList() {
        grant()
        val o = packs()
        assertEquals(SharedPacks.SCHEMA, o["schema"]!!.jsonPrimitive.content)
        assertTrue(o["packs"]!!.jsonArray.isEmpty())
    }

    @Test fun unknownMethodsReturnNothing() {
        grant()
        assertNull(provider.call("pins", null, null))
    }

    @Test fun listsInstalledPacksWithTheirManifestSignatureAndVerifiedFilesOnly() {
        grant()
        install("dc", mapOf("basemap.pmtiles" to "tiles", "cameras.geojson.gz" to "cams"), unverified = mapOf("search.sqlite" to "half"))
        // Being updated: no `.installed` marker, so not shared.
        PackStore(app).dir("oregon").apply { mkdirs(); resolve("manifest.json").writeText("{}") }
        val list = packs()["packs"]!!.jsonArray
        assertEquals(1, list.size)
        val p = list.single().jsonObject
        assertEquals("dc", p["region"]!!.jsonPrimitive.content)
        assertEquals("2026-12-01", p["build"]!!.jsonPrimitive.content)
        assertEquals(PackStore(app).file("dc", "manifest.json").readText(), p["manifest"]!!.jsonPrimitive.content)
        assertEquals("c2ln", p["signature"]!!.jsonPrimitive.content)
        val files = p["files"]!!.jsonObject
        assertEquals(setOf("basemap.pmtiles", "cameras.geojson.gz"), files.keys)
        assertEquals(sha("tiles"), files["basemap.pmtiles"]!!.jsonObject["sha256"]!!.jsonPrimitive.content)
    }

    @Test fun aPackWithoutAKeptSignatureHasNoSignatureField() {
        grant()
        install("dc", mapOf("basemap.pmtiles" to "tiles"), sig = false)
        assertNull(packs()["packs"]!!.jsonArray.single().jsonObject["signature"])
    }

    @Test fun opensOnlySharedFilesReadOnly() {
        grant()
        install("dc", mapOf("basemap.pmtiles" to "tiles"), unverified = mapOf("search.sqlite" to "half"))
        val text = ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri("dc/basemap.pmtiles"), "r")).use { it.readBytes().decodeToString() }
        assertEquals("tiles", text)
        assertFailsWith<SecurityException> { provider.openFile(uri("dc/basemap.pmtiles"), "rw") }
        assertFailsWith<FileNotFoundException> { provider.openFile(uri("dc/search.sqlite"), "r") }
        assertFailsWith<FileNotFoundException> { provider.openFile(uri("dc/manifest.json"), "r") }
        assertFailsWith<FileNotFoundException> { provider.openFile(uri("dc/..%2F..%2Fsettings"), "r") }
        assertFailsWith<FileNotFoundException> { provider.openFile(uri("oregon/basemap.pmtiles"), "r") }
    }
}

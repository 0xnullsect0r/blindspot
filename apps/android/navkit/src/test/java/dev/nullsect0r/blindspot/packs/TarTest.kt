package dev.nullsect0r.blindspot.packs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class TarTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun header(name: String, size: Int, type: Char = '0'): ByteArray {
        val h = ByteArray(512)
        name.toByteArray().copyInto(h, 0)
        "%011o".format(size).toByteArray().copyInto(h, 124)
        h[156] = type.code.toByte()
        "ustar".toByteArray().copyInto(h, 257)
        return h
    }

    private fun tar(vararg files: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, data) in files) {
            out.write(header(name, data.size)); out.write(data)
            out.write(ByteArray((512 - data.size % 512) % 512))
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    @Test fun extracts_tiles_and_lists_them() {
        val listed = ArrayList<String>()
        val data = ByteArray(700) { it.toByte() }
        Tar.extract(ByteArrayInputStream(tar("./2/000/123.gph" to data, "config.json" to "{}".toByteArray())), tmp.root) { listed += it }
        assertEquals(listOf("2/000/123.gph"), listed)
        assertTrue(java.io.File(tmp.root, "2/000/123.gph").readBytes().contentEquals(data))
        assertEquals("{}", java.io.File(tmp.root, "config.json").readText())
    }

    @Test fun rejects_paths_outside_the_tile_tree() {
        assertThrows(PackException::class.java) {
            Tar.extract(ByteArrayInputStream(tar("2/../../evil.gph" to ByteArray(3))), tmp.newFolder("tiles")) {}
        }
    }
}

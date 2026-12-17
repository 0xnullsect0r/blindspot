package dev.nullsect0r.blindspot.packs

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MixedBuildsTest {
    private fun pack(region: String, valhalla: String?, build: String = "2026-12-13") =
        Manifest("blindspot-pack/1", region, region, build, null, listOf(0.0, 0.0, 1.0, 1.0), valhalla, 0, emptyMap())

    @Test fun oneSharedBuildIsNotMixed() =
        assertFalse(PackStore.mixedBuilds(listOf(pack("oregon", "2026-12-13"), pack("washington", "2026-12-13"))))

    @Test fun twoSharedBuildsAreMixed() =
        assertTrue(PackStore.mixedBuilds(listOf(pack("oregon", "2026-12-13"), pack("washington", "2027-01-10", "2027-01-10"))))

    @Test fun standalonePacksNeverMakeItMixed() {
        val alaska = pack("alaska", "2026-12-17-alaska", "2026-12-17")
        val hawaii = pack("hawaii", "2026-12-17-hawaii", "2026-12-17")
        assertTrue(alaska.standalone)
        assertFalse(PackStore.mixedBuilds(listOf(pack("washington", "2026-12-13"), alaska, hawaii)))
        assertFalse(PackStore.mixedBuilds(listOf(alaska, hawaii)))
    }

    @Test fun oldPacksWithoutValhallaBuildUseTheirBuild() {
        assertFalse(pack("oregon", null).standalone)
        assertTrue(PackStore.mixedBuilds(listOf(pack("oregon", null, "2026-12-01"), pack("washington", "2026-12-13"))))
    }
}

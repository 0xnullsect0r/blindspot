package dev.nullsect0r.blindspot.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.theme.*

private val NOTICES = listOf(
    "Blindspot" to "AGPL-3.0. © Ari Cummings and contributors.",
    "OpenStreetMap data" to "© OpenStreetMap contributors, ODbL 1.0. Roads, places, search and camera locations.",
    "DeFlock" to "Camera data compiled from OpenStreetMap (ODbL).",
    "Ghost Kit feed" to "Verified camera sightings, ODbL 1.0.",
    "Protomaps basemap" to "Map tiles from the Protomaps daily build of OpenStreetMap (ODbL); styles by Blindspot.",
    "Valhalla" to "MIT. Routing engine, via valhalla-mobile (MIT, Rallista).",
    "MapLibre Native" to "BSD-2-Clause. Map rendering.",
    "IBM Plex" to "SIL Open Font License 1.1.",
    "Noto Sans glyphs" to "SIL Open Font License 1.1, via protomaps/basemaps-assets.",
    "SQLCipher" to "BSD-3-Clause (Zetetic). Encrypted database and FTS5 search.",
    "Bouncy Castle" to "MIT. Ed25519 signatures for region packs.",
    "ZXing" to "Apache-2.0. QR codes.",
    "OkHttp" to "Apache-2.0.",
    "AndroidX, Jetpack Compose, Kotlin, kotlinx" to "Apache-2.0.",
    "US Census ZCTA gazetteer" to "Public domain. ZIP code centres.",
)

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    Screen("Third-party notices", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            NOTICES.forEachIndexed { i, (n, t) -> NumberedRow(i + 1, n, t) }
        }
    }
}

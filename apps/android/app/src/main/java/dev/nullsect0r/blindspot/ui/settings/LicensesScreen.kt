package dev.nullsect0r.blindspot.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.theme.*

/** Names stay as published; the descriptions are translated. */
private val NOTICES = listOf(
    "Blindspot" to R.string.licenses_blindspot,
    "OpenStreetMap data" to R.string.licenses_osm,
    "DeFlock" to R.string.licenses_deflock,
    "Ghost Kit feed" to R.string.licenses_ghostkit,
    "Protomaps basemap" to R.string.licenses_protomaps,
    "Valhalla" to R.string.licenses_valhalla,
    "MapLibre Native" to R.string.licenses_maplibre,
    "IBM Plex" to R.string.licenses_ofl,
    "Noto Sans glyphs" to R.string.licenses_noto,
    "SQLCipher" to R.string.licenses_sqlcipher,
    "Bouncy Castle" to R.string.licenses_bouncycastle,
    "ZXing" to R.string.licenses_zxing,
    "OkHttp" to R.string.licenses_apache,
    "AndroidX, Jetpack Compose, Kotlin, kotlinx" to R.string.licenses_apache,
    "US Census ZCTA gazetteer" to R.string.licenses_census,
)

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    Screen(stringResource(R.string.licenses_title), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            NOTICES.forEachIndexed { i, (n, t) -> NumberedRow(i + 1, n, stringResource(t)) }
        }
    }
}

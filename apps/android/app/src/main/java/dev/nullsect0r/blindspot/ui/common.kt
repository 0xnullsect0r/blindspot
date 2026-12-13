package dev.nullsect0r.blindspot.ui

import androidx.compose.ui.res.stringResource
import dev.nullsect0r.blindspot.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.ui.theme.*

object Routes {
    const val HOME = "home"
    const val NAVIGATE = "navigate"
    const val REGIONS = "regions"
    const val CAMERAS = "cameras"
    const val TRIPS = "trips"
    const val LEARN = "learn"
    const val SETTINGS = "settings"
    const val LICENSES = "licenses"
    const val OSM_EDIT = "osm/{id}"
    fun osmEdit(id: String) = "osm/" + android.net.Uri.encode(id)
}

/** A document screen: back, a mono title, then one scrolling column. */
@Composable
fun Screen(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Tokens.ink).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BsIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back), onBack, filled = false)
            Spacer(Modifier.width(4.dp))
            Text(title, style = Type.h2, color = Tokens.bone, modifier = Modifier.weight(1f).semantics { heading() })
            actions()
        }
        Rule(color = Tokens.edge)
        Column(Modifier.fillMaxSize().navigationBarsPadding(), content = content)
    }
}

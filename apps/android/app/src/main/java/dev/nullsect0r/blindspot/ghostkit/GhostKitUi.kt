package dev.nullsect0r.blindspot.ghostkit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.nav.PinAlert
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.ui.theme.Tokens
import dev.nullsect0r.blindspot.ui.theme.Type
import kotlin.math.roundToInt

/** A compact Ghost Kit alert under the camera alert on the navigation screen. */
@Composable
fun GhostKitAlertRow(a: GhostAlert, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).background(Tokens.ink2).border(1.dp, Tokens.lineStrong).padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Sensors, null, Modifier.size(24.dp), tint = Tokens.bone)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ghostkit_alert_title, GhostKitText.category(ctx, a.category)), style = Type.bodyStrong, color = Tokens.bone)
            Text(stringResource(R.string.ghostkit_alert_sub, listOf(a.vendor, a.device).filter { it.isNotBlank() }.joinToString(" · "), (a.confidence * 100).roundToInt()),
                style = Type.small, color = Tokens.paper)
        }
    }
}

/**
 * A Ghost Kit sighting on the route ahead, in the same place as [GhostKitAlertRow]: "Ghost Kit sighting: police gear",
 * "600 m ahead · 2 h ago". [distanceM] is live (the pin's place on the route minus the distance travelled).
 */
@Composable
fun GhostKitPinAlertRow(a: PinAlert, distanceM: Double, units: Units, nowMs: Long, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Row(
        // Semantics before the padding so the announced node is the whole ≥ 48 dp row.
        modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .background(Tokens.ink2).border(1.dp, Tokens.lineStrong).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Visibility, null, Modifier.size(24.dp), tint = Tokens.bone)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(GhostKitText.pinTitle(ctx, a), style = Type.bodyStrong, color = Tokens.bone)
            Text(GhostKitText.pinLine(ctx, distanceM, a.pin.lastSeenMs, units, nowMs), style = Type.small, color = Tokens.paper)
        }
    }
}

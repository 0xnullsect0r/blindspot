package dev.nullsect0r.blindspot.ui.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Straight
import androidx.compose.material.icons.outlined.TurnLeft
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.material.icons.outlined.TurnSlightLeft
import androidx.compose.material.icons.outlined.TurnSlightRight
import androidx.compose.material.icons.outlined.UTurnLeft
import androidx.compose.ui.graphics.vector.ImageVector
import dev.nullsect0r.blindspot.core.avoid.Step

/** The icon for a maneuver (OSRM type + modifier), on the phone's banner and the car's turn card. */
@Suppress("DEPRECATION") // RotateRight: the outlined, non-mirrored glyph is the one wanted
fun maneuverIcon(s: Step?): ImageVector = when {
    s == null -> Icons.Outlined.Navigation
    s.type == "arrive" -> Icons.Outlined.Flag
    s.type == "roundabout" || s.type == "rotary" || s.type == "exit roundabout" -> Icons.Outlined.RotateRight
    s.modifier == "uturn" -> Icons.Outlined.UTurnLeft
    s.modifier == "sharp left" || s.modifier == "left" -> Icons.Outlined.TurnLeft
    s.modifier == "sharp right" || s.modifier == "right" -> Icons.Outlined.TurnRight
    s.modifier == "slight left" -> Icons.Outlined.TurnSlightLeft
    s.modifier == "slight right" -> Icons.Outlined.TurnSlightRight
    s.type == "merge" -> Icons.Outlined.Merge
    s.type == "fork" -> Icons.Outlined.ForkRight
    else -> Icons.Outlined.Straight
}

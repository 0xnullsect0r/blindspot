package dev.nullsect0r.blindspot.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.nullsect0r.blindspot.R

/**
 * The house style (aricummings.com design-system/shared/MASTER.md) on a phone: dark only, IBM
 * Plex Mono for the name, headings, labels and every number, IBM Plex Sans for body text, 0
 * radius, 1px borders, no shadows or glow, one accent (signal green) on actions and links only.
 * Colours come only from [Tokens] (generated from the shared tokens.json).
 */
val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_400, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_500, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_600, FontWeight.SemiBold),
    Font(R.font.ibm_plex_mono_700, FontWeight.Bold),
)

val PlexSans = FontFamily(
    Font(R.font.ibm_plex_sans_400, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_500, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_600, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_700, FontWeight.Bold),
)

object Type {
    /** Numbers: distances, times, counts. Tabular lining figures. */
    fun num(size: TextUnit, weight: FontWeight = FontWeight.SemiBold) = TextStyle(
        fontFamily = PlexMono, fontWeight = weight, fontSize = size, lineHeight = size * 1.1f,
        fontFeatureSettings = "tnum, lnum",
    )

    val h1 = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 30.sp, letterSpacing = (-0.01).em)
    val h2 = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 26.sp)
    val h3 = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)

    /** Labels: 12 sp mono uppercase, tracked 0.08em (callers uppercase the text). */
    val label = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.08.em)

    val body = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.Medium)
    val small = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val control = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.04.em)

    /** BLINDSPOT: the wordmark. */
    val wordmark = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 0.14.em)
}

/** Motion (docs/spec/motion.md). [Motion.reduced] is the system "remove animations" setting. */
data class Motion(val reduced: Boolean) {
    val small get() = if (reduced) 0 else 120
    val medium get() = if (reduced) 0 else 200
    val large get() = if (reduced) 0 else 300
}

val LocalMotion = staticCompositionLocalOf { Motion(false) }

@Composable
fun BlindspotTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    val ctx = LocalContext.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }
    val reduced = remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val t = Tokens
    val scheme = darkColorScheme(
        primary = t.accent, onPrimary = t.ink, primaryContainer = t.ink3, onPrimaryContainer = t.bone,
        secondary = t.accentBright, onSecondary = t.ink, secondaryContainer = t.ink3, onSecondaryContainer = t.bone,
        tertiary = t.accentBright, onTertiary = t.ink,
        background = t.ink, onBackground = t.bone, surface = t.ink2, onSurface = t.bone,
        surfaceVariant = t.ink3, onSurfaceVariant = t.paper, outline = t.lineStrong, outlineVariant = t.line,
        error = t.danger, onError = t.ink, surfaceTint = Color.Transparent,
        surfaceContainerLowest = t.ink, surfaceContainerLow = t.ink2, surfaceContainer = t.ink2,
        surfaceContainerHigh = t.ink3, surfaceContainerHighest = t.ink3, inverseSurface = t.bone, inverseOnSurface = t.ink,
        scrim = t.scrim,
    )
    val square = RoundedCornerShape(0)
    val typography = Typography(
        displayLarge = Type.h1, displayMedium = Type.h1, displaySmall = Type.h2,
        headlineLarge = Type.h1, headlineMedium = Type.h2, headlineSmall = Type.h2,
        titleLarge = Type.h2, titleMedium = Type.h3, titleSmall = Type.h3.copy(fontSize = 15.sp),
        bodyLarge = Type.body, bodyMedium = Type.small, bodySmall = Type.small.copy(fontSize = 13.sp),
        labelLarge = Type.control, labelMedium = Type.label, labelSmall = Type.label,
    )
    CompositionLocalProvider(
        LocalMotion provides Motion(reduced),
        LocalTextSelectionColors provides TextSelectionColors(t.accentBright, t.accent.copy(alpha = 0.4f)),
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = Shapes(square, square, square, square, square), content = content)
    }
}

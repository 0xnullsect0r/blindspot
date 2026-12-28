package dev.nullsect0r.blindspot.ui

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.ui.nav.ManeuverBanner
import dev.nullsect0r.blindspot.geoQuery
import dev.nullsect0r.blindspot.ui.theme.BlindspotTheme
import dev.nullsect0r.blindspot.ui.theme.Readout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Found by the TalkBack pass on the emulator (2026-12-27, HANDOFF.md). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ReadoutSemanticsTest {
    @get:Rule val compose = createComposeRule()

    /** TalkBack read the nav screen's ARRIVE/TIME/LEFT one character at a time ("8", ":", "1", "2", ...). */
    @Test fun aReadoutIsOneSpokenValue() {
        compose.setContent { BlindspotTheme { Readout("Arrive", "8:12 PM") } }
        compose.onNodeWithContentDescription("8:12 PM", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("8", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText(":", useUnmergedTree = true).assertCountEquals(0)
    }

    /** The banner was ~5 TalkBack stops ("250 ft", the instruction, "THEN", the street): now one live heading. */
    @Test fun theManeuverBannerIsOneStop() {
        val step = Step("Turn right onto Northwest Broadway.", "turn", "right", "Northwest Broadway", null, 400.0, 30.0, 0)
        val after = Step("Turn left onto Northwest Couch Street.", "turn", "left", "Northwest Couch Street", null, 200.0, 20.0, 5)
        compose.setContent { BlindspotTheme { ManeuverBanner(step, 76.0, after, Units.IMPERIAL, arrived = false) } }
        // In the merged tree all four texts belong to the same node.
        compose.onNodeWithText("Turn right onto Northwest Broadway.", substring = true)
            .assert(androidx.compose.ui.test.hasText("Northwest Couch Street", substring = true))
            .assert(androidx.compose.ui.test.hasText("250 ft", substring = true))
        compose.onAllNodesWithText("Northwest Couch Street", substring = true).assertCountEquals(1)
    }

    /** Every geo: link crashed the app: Uri.getQueryParameter throws on opaque URIs. */
    @Test fun geoLinksGiveTheirQuery() {
        assertEquals("45.52,-122.68(Test)", geoQuery(Uri.parse("geo:45.52,-122.68?q=45.52,-122.68(Test)")))
        assertEquals("1600 Main St", geoQuery(Uri.parse("geo:0,0?q=1600%20Main%20St")))
        assertNull(geoQuery(Uri.parse("geo:45.52,-122.68")))
    }
}

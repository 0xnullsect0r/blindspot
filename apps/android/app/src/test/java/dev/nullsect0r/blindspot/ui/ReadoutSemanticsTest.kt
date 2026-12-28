package dev.nullsect0r.blindspot.ui

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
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

    /** Every geo: link crashed the app: Uri.getQueryParameter throws on opaque URIs. */
    @Test fun geoLinksGiveTheirQuery() {
        assertEquals("45.52,-122.68(Test)", geoQuery(Uri.parse("geo:45.52,-122.68?q=45.52,-122.68(Test)")))
        assertEquals("1600 Main St", geoQuery(Uri.parse("geo:0,0?q=1600%20Main%20St")))
        assertNull(geoQuery(Uri.parse("geo:45.52,-122.68")))
    }
}

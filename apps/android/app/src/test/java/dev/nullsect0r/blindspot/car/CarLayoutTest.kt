package dev.nullsect0r.blindspot.car

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.nullsect0r.blindspot.car.auto.CarHud
import dev.nullsect0r.blindspot.car.auto.CarHudActions
import dev.nullsect0r.blindspot.car.auto.CarHudState
import dev.nullsect0r.blindspot.car.auto.CarLayout
import dev.nullsect0r.blindspot.car.auto.CarPlace
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.nav.Mode
import dev.nullsect0r.blindspot.ui.theme.BlindspotTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** On a small car screen the "where to" panel folds into one button so the map stays visible (Ari's GTI). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CarLayoutTest {
    @get:Rule val compose = createComposeRule()

    /** Sizes in the HUD's dp (screen px / density / CAR_SCALE). */
    @Test fun smallScreensAreCompactLargeOnesAreNot() {
        assertTrue(CarLayout.compact(550f, 330f))   // 800x480 head unit
        assertTrue(CarLayout.compact(400f, 330f))   // the same with Android Auto's media card open
        assertTrue(CarLayout.compact(880f, 460f))   // 1280x720, minus Android Auto's bars
        assertTrue(CarLayout.compact(500f, 700f))   // tall but narrow (portrait split)
        assertFalse(CarLayout.compact(1320f, 740f)) // 1920x1080
        assertFalse(CarLayout.compact(900f, 600f))
    }

    private val st = CarHudState(
        mode = Mode.IDLE, progress = null, option = null, destName = null, alert = null, rerouting = false, muted = false,
        units = Units.IMPERIAL, camerasWithinMile = 0, following = true, overview = false,
        places = listOf(CarPlace("Home", null, 45.5, -122.6, dev.nullsect0r.blindspot.data.PlaceKind.HOME)),
    )

    private val act = object : CarHudActions {
        override fun mute() {}; override fun end() {}; override fun start() {}; override fun clear() {}; override fun freeDrive() {}
        override fun zoom(delta: Double) {}; override fun recenter() {}; override fun toggleOverview() {}; override fun toggleDestinations() {}
        override fun go(p: CarPlace) {}; override fun search() {}; override fun select(kind: OptionKind) {}
    }

    @Config(qualifiers = "w550dp-h330dp")
    @Test fun aSmallScreenShowsOneButtonThatOpensAndClosesThePanel() {
        compose.setContent { BlindspotTheme { CarHud(st, null, act) } }
        compose.onAllNodesWithText("Search", ignoreCase = true).assertCountEquals(0)
        compose.onNodeWithText("Where to?", ignoreCase = true).performClick()
        compose.onNodeWithText("Search", ignoreCase = true).assertExists()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onAllNodesWithText("Search", ignoreCase = true).assertCountEquals(0)
        compose.onNodeWithText("Where to?", ignoreCase = true).assertExists()
    }

    @Config(qualifiers = "w1320dp-h740dp")
    @Test fun aLargeScreenKeepsThePanelOpen() {
        compose.setContent { BlindspotTheme { CarHud(st, null, act) } }
        compose.onNodeWithText("Search", ignoreCase = true).assertExists()
        compose.onAllNodesWithText("Where to?", ignoreCase = true).assertCountEquals(0)
    }
}

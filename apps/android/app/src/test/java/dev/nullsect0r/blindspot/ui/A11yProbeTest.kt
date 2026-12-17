package dev.nullsect0r.blindspot.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import androidx.compose.ui.unit.dp
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityViewCheckException
import org.junit.Rule
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
@OptIn(ExperimentalRoborazziApi::class)
class A11yProbeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    /** Guards the guard: the checks in [StatesScreenshotTest] must still catch a too-small, tappable box under Robolectric. */
    @Test fun catchesATinyTarget() {
        compose.setContent { Box(Modifier.size(20.dp).semantics { contentDescription = "x" }.clickable {}) }
        assertFailsWith<AccessibilityViewCheckException> { compose.onRoot().checkRoboAccessibility(RoborazziATFAccessibilityCheckOptions(failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning)) }
    }
}

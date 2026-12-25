package dev.nullsect0r.blindspot.ui

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.GpsNotFixed
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.VoiceOverOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.WorkInfo
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.github.takahirom.roborazzi.captureRoboImage
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.CrashScreen
import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.avoid.Exposure
import dev.nullsect0r.blindspot.core.avoid.Lane
import dev.nullsect0r.blindspot.core.avoid.NoRouteReason
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.Plan
import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.core.avoid.Unavoidable
import dev.nullsect0r.blindspot.core.avoid.UnavoidableReason
import dev.nullsect0r.blindspot.core.geo.CameraHit
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.data.AppSettings
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.packs.PackWorker
import dev.nullsect0r.blindspot.packs.RegionInfo
import dev.nullsect0r.blindspot.ui.home.HomeVm
import dev.nullsect0r.blindspot.ui.home.NoPackPanel
import dev.nullsect0r.blindspot.ui.home.PlanPanel
import dev.nullsect0r.blindspot.ui.home.PlanUi
import dev.nullsect0r.blindspot.ui.home.Stop
import dev.nullsect0r.blindspot.ui.nav.ManeuverBanner
import dev.nullsect0r.blindspot.ui.onboarding.Onboarding
import dev.nullsect0r.blindspot.ui.regions.RegionRow
import dev.nullsect0r.blindspot.ui.theme.Banner
import dev.nullsect0r.blindspot.ui.theme.BlindspotTheme
import dev.nullsect0r.blindspot.ui.theme.Chip
import dev.nullsect0r.blindspot.ui.theme.LabelRule
import dev.nullsect0r.blindspot.ui.theme.StateView
import dev.nullsect0r.blindspot.ui.theme.Tokens
import dev.nullsect0r.blindspot.ui.theme.Type
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import java.util.UUID

private const val PHONE = "w411dp-h891dp-xxhdpi"
/** The plan panel is taller than a screen when a route is ready; a tall "phone" shows all of it. */
private const val PHONE_TALL = "w411dp-h1500dp-xxhdpi"
private const val PHONE_ES = "es-w411dp-h891dp-xxhdpi"
private const val PHONE_TALL_ES = "es-w411dp-h1500dp-xxhdpi"

/**
 * The designed states of PLAN §9 / docs/spec/states.md, rendered on the JVM (Robolectric, native
 * graphics) and compared with the PNGs in src/test/screenshots by Roborazzi. Each state renders
 * the composable the app uses for it, with fake data; screens that are only a MapLibre map can't
 * be drawn here and are left out (docs/status.md).
 *
 *   record: ./gradlew :app:recordRoborazziGithubDebug    verify: ./gradlew :app:verifyRoborazziGithubDebug
 *
 * The test application is a plain [Application]: the real [App] opens the SQLCipher database
 * (a native library) in onCreate. Composables that need the graph get a hand-built [App] whose
 * [Graph] is never started (no database, workers or camera load).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = PHONE)
@OptIn(ExperimentalRoborazziApi::class)
class StatesScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun str(id: Int, vararg args: Any): String = ctx.getString(id, *args)

    @Before fun zone() {
        // The suggested region comes from the time zone (PLAN §9); pin it so Oregon is suggested.
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
    }

    // ---- Harness ------------------------------------------------------------------------------

    private val a11y = RoborazziATFAccessibilityCheckOptions(failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning)
    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    private fun shot(name: String, node: SemanticsNodeInteraction = compose.onNodeWithTag(FRAME)) {
        compose.waitForIdle()
        node.captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)
        // Each state also passes Google's Accessibility Test Framework (labels, touch targets, contrast
        // measured on the rendered pixels, clipped text), failing on warnings too.
        compose.onRoot().checkRoboAccessibility(a11y, options)
    }

    /** A phone screen in the app's theme: ink ground, content from the top (or filling it). */
    private fun phone(fill: Boolean = true, content: @Composable ColumnScope.() -> Unit) = compose.setContent {
        BlindspotTheme {
            Column(
                (if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).background(Tokens.ink).testTag(FRAME),
                content = content,
            )
        }
    }

    /** An [App] with an unstarted [Graph], for composables that read `applicationContext as App`. */
    private fun fakeApp(): App = App().also { app ->
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }.invoke(app, ctx)
        app.graph = Graph(app)
    }

    private fun assertTarget(node: SemanticsNodeInteraction) { node.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
    private fun button(text: String) = compose.onNodeWithText(text, ignoreCase = true)

    // ---- Fixtures -----------------------------------------------------------------------------

    private val start = LatLon(45.5122, -122.6587)
    private val dest = LatLon(45.5231, -122.6814)
    private val steps = listOf(
        Step("Head west on SE Hawthorne Blvd", "depart", null, "SE Hawthorne Blvd", null, 1800.0, 240.0, 0),
        Step("Turn right onto SE Grand Ave", "turn", "right", "SE Grand Ave", null, 1200.0, 180.0, 1),
        Step("Turn left onto W Burnside St", "turn", "left", "W Burnside St", null, 900.0, 160.0, 2),
        Step("Arrive at Powell's City of Books", "arrive", null, null, null, 0.0, 0.0, 3),
    )
    private fun cam(n: Int, brand: String? = "Flock Safety") = Camera("osm:$n", LatLon(45.515 + n * 0.002, -122.665 - n * 0.003), listOf(270.0), brand = brand)
    private fun hit(n: Int, seg: Int, along: Double) = CameraHit(cam(n), seg, 12.0, along)
    private fun option(kind: OptionKind, min: Double, km: Double, hits: List<CameraHit>, extraS: Double = 0.0, within: Boolean = true) = RouteOption(
        kind, Route(listOf(start, LatLon(45.515, -122.665), LatLon(45.52, -122.67), dest), min * 60, km * 1000, steps),
        hits, Exposure.of(hits.size), hits.size * 40.0, extraS, if (extraS > 0) 100 * extraS / ((min * 60) - extraS) else 0.0, within, emptyList(),
    )
    private val stops get() = listOf(Stop(start, str(R.string.home_my_location)), Stop(dest, "Powell's City of Books"))

    private fun planPanel(ui: PlanUi, settings: AppSettings = AppSettings()) {
        val vm = HomeVm(fakeApp()).apply { this.stops.value = this@StatesScreenshotTest.stops; planUi.value = ui }
        phone { PlanPanel(vm, settings) }
    }

    // ---- First run ----------------------------------------------------------------------------

    @Composable private fun WithApp(app: App, content: @Composable () -> Unit) {
        val base = LocalContext.current
        val wrapped = object : ContextWrapper(base) { override fun getApplicationContext(): Context = app }
        CompositionLocalProvider(LocalContext provides wrapped, content = content)
    }

    private fun onboarding() {
        val app = fakeApp()
        compose.setContent { BlindspotTheme { Box(Modifier.testTag(FRAME)) { WithApp(app) { Onboarding {} } } } }
    }

    @Test fun onboarding_1_intro() {
        onboarding()
        compose.onNodeWithText(str(R.string.onboarding_intro_title)).assertIsDisplayed()
        assertTarget(button(str(R.string.common_continue)))
        shot("onboarding_1_intro")
    }

    @Test fun onboarding_2_location() {
        onboarding()
        button(str(R.string.common_continue)).performClick()
        compose.onNodeWithText(str(R.string.onboarding_location_title)).assertIsDisplayed()
        assertTarget(button(str(R.string.onboarding_allow_location)))
        assertTarget(button(str(R.string.common_not_now)))
        shot("onboarding_2_location")
    }

    @Test fun onboarding_3_region() {
        onboarding()
        button(str(R.string.common_continue)).performClick()
        button(str(R.string.common_not_now)).performClick()
        compose.onNodeWithText(str(R.string.onboarding_region_title)).assertIsDisplayed()
        assertTarget(button(str(R.string.onboarding_region_download, "Oregon")))
        assertTarget(button(str(R.string.onboarding_choose_later)))
        shot("onboarding_3_region")
    }

    // ---- Home: no pack, offline, location denied, mixed builds, empty recents -----------------

    private fun noPack() {
        val oregon = fakeApp().graph.packs.bundledRegions.first { it.id == "oregon" }
        phone { NoPackPanel(oregon) {} }
        compose.onNodeWithText(str(R.string.nopack_title)).assertIsDisplayed()
        assertTarget(button(str(R.string.nopack_download, "Oregon")))
        assertTarget(button(str(R.string.nopack_choose_another)))
    }

    @Test fun home_no_pack() { noPack(); shot("home_no_pack") }

    @Config(qualifiers = PHONE_ES)
    @Test fun home_no_pack_es() { noPack(); shot("home_no_pack_es") }

    @Test fun home_banners() {
        // The top of Home with every status at once: the offline chip, mixed builds, location denied.
        phone(fill = false) {
            Column(Modifier.padding(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(str(R.string.home_in_view, 12, 3480), icon = Icons.Outlined.Videocam, color = Tokens.bone)
                    Chip(str(R.string.offline_chip), icon = Icons.Outlined.CloudOff)
                }
                Box(Modifier.padding(top = 8.dp)) { Banner(str(R.string.home_mixed_builds), Icons.Outlined.Warning, action = str(R.string.home_update_all), onAction = {}) }
                Box(Modifier.padding(top = 8.dp)) { Banner(str(R.string.home_location_off), Icons.Outlined.LocationOff, action = str(R.string.common_settings), onAction = {}) }
            }
        }
        compose.onNodeWithText(str(R.string.offline_chip), ignoreCase = true).assertIsDisplayed()
        assertTarget(button(str(R.string.home_update_all)))
        assertTarget(button(str(R.string.common_settings)))
        shot("home_banners_offline_mixed_location")
    }

    @Test fun home_recents_empty() {
        phone(fill = false) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                LabelRule(str(R.string.home_recent))
                Text(str(R.string.home_recents_empty), style = Type.small, color = Tokens.label, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
        compose.onNodeWithText(str(R.string.home_recents_empty)).assertIsDisplayed()
        shot("empty_recents")
    }

    // ---- Plan: working, no route, missing region, over budget, unavoidable --------------------

    @Test fun plan_working() {
        planPanel(PlanUi.Working(dev.nullsect0r.blindspot.core.avoid.PlanStage.Avoiding(3)))
        compose.onNodeWithText(ctx.resources.getQuantityString(R.plurals.plan_stage_avoiding, 3, 3)).assertIsDisplayed()
        shot("plan_working")
    }

    @Test fun plan_no_route() {
        planPanel(PlanUi.Failed("No road connects these places", NoRouteReason.NO_ROAD), AppSettings(budgetPct = 30))
        compose.onNodeWithText("No road connects these places").assertIsDisplayed()
        assertTarget(button(str(R.string.common_try_again)))
        assertTarget(button(str(R.string.plan_no_detour_limit)))
        shot("plan_no_route")
    }

    @Test fun plan_missing_region() {
        planPanel(PlanUi.Failed(str(dev.nullsect0r.blindspot.navkit.R.string.routing_need_region_named, "Washington"), NoRouteReason.MISSING_PACK))
        compose.onNodeWithText(str(dev.nullsect0r.blindspot.navkit.R.string.routing_need_region_named, "Washington")).assertIsDisplayed()
        shot("plan_missing_region")
    }

    private fun overBudgetPlan() = Plan(
        listOf(
            option(OptionKind.FASTEST, 24.0, 9.6, listOf(hit(1, 0, 400.0), hit(2, 1, 2100.0), hit(3, 2, 3300.0))),
            option(OptionKind.FEWEST, 72.0, 31.0, emptyList(), extraS = 48 * 60.0, within = false),
            option(OptionKind.BALANCED, 30.0, 11.2, listOf(hit(3, 2, 3300.0)), extraS = 6 * 60.0),
        ),
        OptionKind.BALANCED, emptyList(), fewestOverBudgetS = 48 * 60.0, elapsedMs = 1840,
    )

    private fun overBudget() {
        planPanel(PlanUi.Ready(overBudgetPlan(), OptionKind.BALANCED))
        val ctxName = str(R.string.plan_option_balanced)
        compose.onNodeWithText(str(R.string.plan_fewest_adds, "48 min", ctxName)).assertIsDisplayed()
        assertTarget(button(str(R.string.plan_show_it)))
        assertTarget(button(str(R.string.plan_start)))
    }

    @Config(qualifiers = PHONE_TALL)
    @Test fun plan_over_budget() { overBudget(); shot("plan_over_budget") }

    @Config(qualifiers = PHONE_TALL_ES)
    @Test fun plan_over_budget_es() { overBudget(); shot("plan_over_budget_es") }

    @Config(qualifiers = PHONE_TALL)
    @Test fun plan_unavoidable() {
        val atStart = hit(1, 0, 150.0); val noWay = hit(4, 2, 3600.0)
        val plan = Plan(
            listOf(
                option(OptionKind.FASTEST, 22.0, 9.1, listOf(atStart, hit(2, 1, 1900.0), noWay)),
                option(OptionKind.FEWEST, 27.0, 10.4, listOf(atStart, noWay), extraS = 5 * 60.0),
            ),
            OptionKind.FEWEST,
            listOf(Unavoidable(atStart.camera, UnavoidableReason.AT_START), Unavoidable(noWay.camera, UnavoidableReason.NO_WAY_AROUND)),
            fewestOverBudgetS = null, elapsedMs = 2310,
        )
        planPanel(PlanUi.Ready(plan, OptionKind.FEWEST))
        compose.onNodeWithText(str(R.string.plan_unavoidable_at_start), substring = true).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.plan_unavoidable_no_way_around), substring = true).assertIsDisplayed()
        shot("plan_unavoidable")
    }

    // ---- Navigate: waiting for GPS, no TTS, the maneuver banner -------------------------------

    @Composable private fun NavBanners() {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Banner(ctx.resources.getQuantityString(R.plurals.nav_waiting_gps, 3, 3), Icons.Outlined.GpsNotFixed)
            Banner(str(R.string.nav_no_tts), Icons.Outlined.VoiceOverOff, action = str(R.string.nav_get_it), onAction = {})
        }
    }

    private val turn = steps[1].copy(lanes = listOf(Lane(listOf("left"), false), Lane(listOf("straight"), false), Lane(listOf("right"), true)))

    @Test fun nav_waiting_gps_and_no_tts() {
        phone(fill = false) {
            ManeuverBanner(turn, 320.0, steps[2], Units.IMPERIAL, arrived = false)
            NavBanners()
        }
        compose.onNodeWithText(ctx.resources.getQuantityString(R.plurals.nav_waiting_gps, 3, 3)).assertIsDisplayed()
        assertTarget(button(str(R.string.nav_get_it)))
        shot("nav_waiting_gps_no_tts")
    }

    @Config(qualifiers = PHONE_ES)
    @Test fun nav_waiting_gps_and_no_tts_es() {
        phone(fill = false) {
            ManeuverBanner(turn, 320.0, steps[2], Units.IMPERIAL, arrived = false)
            NavBanners()
        }
        assertTarget(button(str(R.string.nav_get_it)))
        shot("nav_waiting_gps_no_tts_es")
    }

    private val gkAlert = dev.nullsect0r.blindspot.ghostkit.GhostAlert("police", "Axon", "Body camera / TASER", 0.9, "BWCDEVICE in the advert", 0)

    /** A Ghost Kit alert under the maneuver banner (the Ghost Kit link, docs/spec/app-link.md there). */
    @Test fun nav_ghostkit_alert() {
        phone(fill = false) {
            dev.nullsect0r.blindspot.ghostkit.GhostKitAlertRow(gkAlert)
            ManeuverBanner(turn, 320.0, steps[2], Units.IMPERIAL, arrived = false)
        }
        compose.onNodeWithText(str(R.string.ghostkit_alert_title, str(R.string.ghostkit_cat_police))).assertIsDisplayed()
        shot("nav_ghostkit_alert")
    }

    @Config(qualifiers = PHONE_ES)
    @Test fun nav_ghostkit_alert_es() {
        phone(fill = false) {
            dev.nullsect0r.blindspot.ghostkit.GhostKitAlertRow(gkAlert)
            ManeuverBanner(turn, 320.0, steps[2], Units.IMPERIAL, arrived = false)
        }
        shot("nav_ghostkit_alert_es")
    }

    private val pinNow = 1_766_000_000_000L
    private val pinAlert = dev.nullsect0r.blindspot.core.nav.PinAlert(
        dev.nullsect0r.blindspot.core.nav.Pin("gk:1", start, "police", 200.0, pinNow - 2 * 3_600_000, pinNow + 86_400_000), 600.0, 1800.0)

    /** A Ghost Kit sighting on the route ahead, in the same place as the live alert (docs/spec/navigation.md). */
    @Test fun nav_ghostkit_pin_alert() {
        phone(fill = false) {
            dev.nullsect0r.blindspot.ghostkit.GhostKitPinAlertRow(pinAlert, 600.0, Units.METRIC, pinNow)
            ManeuverBanner(turn, 320.0, steps[2], Units.METRIC, arrived = false)
        }
        compose.onNodeWithText(str(R.string.ghostkit_pin_title, str(R.string.ghostkit_cat_police)), substring = true).assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText(str(R.string.ghostkit_pin_ahead_seen, "600 m", str(R.string.ghostkit_ago_h, 2)), substring = true).assertIsDisplayed()
        shot("nav_ghostkit_pin_alert")
    }

    @Config(qualifiers = PHONE_ES)
    @Test fun nav_ghostkit_pin_alert_es() {
        phone(fill = false) {
            dev.nullsect0r.blindspot.ghostkit.GhostKitPinAlertRow(pinAlert, 600.0, Units.METRIC, pinNow)
            ManeuverBanner(turn, 320.0, steps[2], Units.METRIC, arrived = false)
        }
        compose.onNodeWithText(str(R.string.ghostkit_pin_ahead_seen, "600 m", str(R.string.ghostkit_ago_h, 2)), substring = true).assertIsDisplayed()
        shot("nav_ghostkit_pin_alert_es")
    }

    @Test fun nav_maneuver_font_200() {
        // Font scale 200% (a11y.md): the ≥ 40 sp distance and the instruction must not clip.
        phone(fill = false) {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 2f)) {
                ManeuverBanner(turn, 320.0, steps[2], Units.IMPERIAL, arrived = false)
                NavBanners()
            }
        }
        compose.onNodeWithText(turn.instruction).assertIsDisplayed()
        assertTarget(button(str(R.string.nav_get_it)))
        shot("nav_maneuver_font_200")
    }

    @Test fun nav_arrived() {
        phone(fill = false) { ManeuverBanner(steps[3], 0.0, null, Units.IMPERIAL, arrived = true) }
        compose.onNodeWithText(str(R.string.nav_arrived)).assertIsDisplayed()
        shot("nav_arrived")
    }

    // ---- Regions: downloading, failed, offline, mixed builds ----------------------------------

    @Test fun regions_downloading_failed_offline() {
        val running = WorkInfo(
            UUID.randomUUID(), WorkInfo.State.RUNNING, setOf("pack", PackWorker.tag("oregon")),
            progress = Data.Builder().putLong(PackWorker.KEY_DONE, 148_000_000).putLong(PackWorker.KEY_TOTAL, 352_000_000).putString(PackWorker.KEY_FILE, "valhalla_tiles.tar").build(),
        )
        val waiting = WorkInfo(UUID.randomUUID(), WorkInfo.State.ENQUEUED, setOf("pack", PackWorker.tag("idaho")))
        phone {
            Column(Modifier.padding(16.dp)) {
                Banner(str(R.string.regions_offline), Icons.Outlined.CloudOff)
                Box(Modifier.padding(top = 8.dp)) { Banner(str(R.string.regions_mixed_builds), Icons.Outlined.Warning, action = str(R.string.regions_update_all), onAction = {}) }
            }
            RegionRow(RegionInfo("oregon", "Oregon", listOf(-126.388, 41.963, -116.454, 46.303), 352_000_000, 3480, "2026-12-10"), true, true, running, null, {}, {})
            RegionRow(RegionInfo("idaho", "Idaho", listOf(-117.243, 41.988, -111.043, 49.001), 120_000_000, 410, "2026-12-10"), true, false, waiting, null, {}, {})
            RegionRow(RegionInfo("washington", "Washington", listOf(-124.849, 45.543, -116.916, 49.002), 410_000_000, 2210, "2026-12-10"), true, false, null,
                str(dev.nullsect0r.blindspot.navkit.R.string.packs_download_failed, "signature does not match"), {}, {})
        }
        compose.onNodeWithText(str(R.string.regions_progress_mb, "148", "352"), substring = true).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.regions_waiting_connection)).assertIsDisplayed()
        compose.onAllNodesWithText(str(R.string.regions_pause), ignoreCase = true).assertCountEquals(2)
        assertTarget(compose.onAllNodesWithText(str(R.string.regions_pause), ignoreCase = true)[0])
        assertTarget(button(str(R.string.common_retry)))
        assertTarget(button(str(R.string.regions_update_all)))
        shot("regions_downloading_failed_offline")
    }

    // ---- Crash, empty lists -------------------------------------------------------------------

    @Test fun crash() {
        phone { CrashScreen {} }
        compose.onNodeWithText(str(R.string.crash_title)).assertIsDisplayed()
        assertTarget(button(str(R.string.common_continue)))
        shot("crash")
    }

    @Test fun empty_trips() {
        phone { StateView(Icons.Outlined.Timeline, str(R.string.trips_empty_title), str(R.string.trips_empty_body)) }
        compose.onNodeWithText(str(R.string.trips_empty_title)).assertIsDisplayed()
        shot("empty_trips")
    }

    @Test fun empty_marks() {
        phone { StateView(Icons.Outlined.AddAPhoto, str(R.string.cameras_no_marks_title), str(R.string.cameras_no_marks_body)) }
        compose.onNodeWithText(str(R.string.cameras_no_marks_title)).assertIsDisplayed()
        shot("empty_marks")
    }

    private companion object { const val FRAME = "frame" }
}

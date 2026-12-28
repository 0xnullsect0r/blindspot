package dev.nullsect0r.blindspot.ghostkit

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.nav.Pin
import dev.nullsect0r.blindspot.core.nav.PinAlert
import dev.nullsect0r.blindspot.data.Units
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The Android Auto card for a Ghost Kit sighting on the route ahead (what the head unit is handed). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GhostKitCarAlertTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val now = 1_800_000_000_000L
    private fun alert(lastSeen: Long?, distanceM: Double = 600.0) =
        PinAlert(Pin("gk:1", LatLon(45.5, -122.6), "police", 150.0, lastSeen, null), distanceM, 1200.0)

    @Test fun cardHasTheCategoryDistanceAndAge() {
        val a = alert(lastSeen = now - 2 * 3_600_000L)
        val card = GhostKitCarAlert.pinAlert(ctx, a, Units.METRIC, now, 7)
        assertEquals(7, card.id)
        assertEquals(GhostKitLink.ALERT_SHOW_MS, card.durationMillis)
        assertEquals("Ghost Kit sighting: ${GhostKitText.category(ctx, "police")}", card.title.toString())
        assertEquals("600 m ahead · 2 h ago", card.subtitle.toString())
    }

    @Test fun withoutALastSeenTimeTheCardShowsOnlyTheDistance() {
        val card = GhostKitCarAlert.pinAlert(ctx, alert(lastSeen = null, distanceM = 1609.344 * 0.5), Units.IMPERIAL, now, 1)
        assertEquals("0.5 mi ahead", card.subtitle.toString())
    }

    @Test fun ageReadsNaturally() {
        assertEquals("just now", GhostKitText.ago(ctx, now - 30_000, now))
        assertEquals("5 min ago", GhostKitText.ago(ctx, now - 5 * 60_000, now))
        assertEquals("47 h ago", GhostKitText.ago(ctx, now - 47 * 3_600_000L, now))
        assertEquals("3 d ago", GhostKitText.ago(ctx, now - 3 * 86_400_000L, now))
        assertEquals("just now", GhostKitText.ago(ctx, now + 60_000, now)) // a clock ahead never goes negative
    }

    @Test fun aNegativeDistanceIsShownAsZero() {
        assertEquals("0 m ahead", GhostKitText.pinLine(ctx, -12.0, null, Units.METRIC, now))
    }
}

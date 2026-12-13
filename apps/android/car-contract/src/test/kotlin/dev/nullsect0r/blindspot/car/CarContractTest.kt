package dev.nullsect0r.blindspot.car

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CarContractTest {
    @Test fun stateRoundTripsWithStableNames() {
        val s = NavState(Mode.NAVIGATING, next = Maneuver("turn", "left", 120.0, "Baker St"), cameras = listOf(CameraAlertInfo(300.0, "Flock Safety", false, 45.2, -123.2)), muted = true)
        val text = CarContract.encode(s)
        assertTrue("\"type\":\"state\"" in text && "\"mode\":\"navigating\"" in text && "\"contract\":1" in text, text)
        assertEquals(s, (CarContract.decode(text) as Message.State).state)
    }

    @Test fun commandsDecode() {
        val m = CarContract.decode("""{"type":"command","command":"cancelRoute","contract":1}""")
        assertEquals(Command.CANCEL_ROUTE, (m as Message.Cmd).command)
        // Unknown fields from a newer display are ignored.
        assertEquals(Command.MUTE, (CarContract.decode("""{"type":"command","command":"mute","contract":1,"extra":true}""") as Message.Cmd).command)
    }
}

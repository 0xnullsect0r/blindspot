# Navigation (implemented: `core/nav/Navigator.kt`, `app/nav/NavService.kt`)

**Decision (builder, 2026-12-13): own navigator instead of Ferrostar.** PLAN §3 named Ferrostar.
Blindspot uses a small pure-Kotlin navigator over the same OSRM-format responses Ferrostar reads
(Valhalla `format=osrm` with banner and voice instructions). Why: it runs on the JVM, so whole drives
are replayed in unit tests (PLAN M6 "GPX-driven simulated drives"); it drops a native library and
JNA from the APK; and camera alerts, re-routing through the avoidance planner and the house-style
UI needed custom code anyway. The route JSON stays Ferrostar-compatible should we switch back.

- Snaps each fix to the route (forward window, heading-aware), advances steps, speaks each OSRM
  `voiceInstructions` prompt once, reports the speed limit from `annotation.maxspeed`.
- Off-route: 3 consecutive fixes more than 30 m + min(accuracy, 20 m) from the line. A parallel
  street one block away counts as off-route (tested).
- Re-route: from the current fix with the same avoidance settings and the option the driver chose,
  heading passed when moving > 3 m/s; vias already reached are dropped; 8 s cool-down.
- Location: `LocationManager` fused provider (AOSP/microG) else GPS; speed and bearing derived
  from consecutive fixes when the provider leaves them out or reports 0 while moving.
- Alerts (`core/nav/Alerts.kt`): far (default 1300 ft) and near (400 ft) once per camera, per-brand
  mute, quiet hours (visual + haptic only), chime/beep/none, separate volume. Free drive: cameras
  within the far distance and ±40° of the heading.
- Ghost Kit sightings ahead (`core/nav/PinAlerts.kt`, only with Ghost Kit linked; Settings > Alerts,
  on by default): mobile pins within their radius (max 200 m) of the route line are placed along it
  like camera hits; each alerts once per trip (re-routes keep the memory) when it is between 0 and
  max(far distance, 30 s at the current speed, capped at 1.6 km) ahead and hasn't expired. Behind,
  off the route or expired: no alert. Same conventions as a camera alert (haptic, alert sound,
  voice, quiet hours, mute): "Ghost Kit sighting, police gear, 2 hours ago, half a mile ahead". On
  the phone a polite live-region row under the camera alert (live distance, gone when passed or
  after 20 s; a re-route re-places it on the new route, or drops it if the new route misses the
  pin); in Android Auto the host's alert card, like Ghost Kit's live alerts.
- Foreground service (location type) with an ongoing, lock-screen-visible notification: next
  maneuver, next camera, ETA; Mute and End actions.

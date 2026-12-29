# Handoff

State as of 2026-12-27. Milestones and evidence: `docs/status.md`. Plan: `PLAN.md`.

## OpenStreetMap edit round trip (dev server, 2026-12-27)

**Result: works; one bug found and fixed (v0.1.20).**

- Dev server account `blindspot-dev-test` (confirmed via Ari's Proton inbox; password in the Aetheris vault, item
  "OSM dev server (master.apis.dev.openstreetmap.org): blindspot-dev-test").
- OAuth 2 app "Blindspot (dev)", id 1781, **public** (PKCE, no secret; registering defaults to confidential,
  which fails with `invalid_client`), redirect `blindspot://osm-callback` plus `urn:ietf:wg:oauth:2.0:oob`,
  scopes `read_prefs write_api`. Debug builds now use its client id by default
  (`OSM_CLIENT_ID` in `app/build.gradle.kts`; override with `OSM_DEV_CLIENT_ID`).
- Sign-in: the app's PKCE flow (S256 challenge, token exchange with `client_id` + `code_verifier` only) gave
  a token with scope `read_prefs write_api`; `user/details` answered.
- Edits: the exact requests of `Osm.upload` (ported line for line) for add → fix → delete of an ALPR node,
  each in its own changeset (created_by, comment, `#deflock`), changeset closed after each:
  - add: changeset 760014, node 4365934440 v1 with the app's tags;
  - fix: changeset 760015, v2, `camera:direction` 90 → 270;
  - delete: changeset 760016, then `GET node` → 410 Gone.
- **Bug:** the fix read the node's tags from the API XML without decoding entities and re-escaped them, so an
  existing `operator=Smith & Jones PD` came back as `Smith &amp; Jones PD` (v2 on the dev server). On the live
  map every correction of a camera with `&`, `<`, `>` or quotes in a tag would have garbled it. Fixed in
  `Osm.parseNode` (decodes entities; `OsmNodeXmlTest`), released as v0.1.20; the same sequence with decoding
  (changesets 760018–760020, node 4365934441) keeps `Smith & Jones PD` intact.
- Not exercised: the in-app browser sign-in via the `blindspot://osm-callback` redirect and the
  WorkManager upload on a device (the emulator was in use for the TalkBack check). The request sequence and
  the OAuth client are the same, so this is a click-through, not new ground.

## TalkBack check (emulator, 2026-12-27)

**Result: plan → navigate → end works with TalkBack; D1 and D5 fixed in v0.1.21, D2–D4 in v0.1.22.**

Setup: AVD `blindspot-aa-play` (Play image, API 35, 1080x2400 @ 420 dpi), Android Accessibility Suite
15.0.0.639625893 with Google TTS, githubDebug at d1e1f1e, Oregon pack, `adb emu geo fix` in Portland.
`adb shell input` bypasses TalkBack, so gestures went through the emulator console
(`adb emu event mouse x y 0 1|0`: left→right drag = next, double tap = activate); focus order from
screenshots of TalkBack's focus box, labels from `uiautomator dump`. TalkBack's speech itself was not
captured, so the wording below is from node text and descriptions, not heard.

Walk: Home (search, Menu, zoom, My location, camera counter "0 cameras in view, 832 in total", Home/Work
tiles: all labelled, 48 dp) → Plan sheet (heading, Route options, Start over, Start/Destination, Swap, Add
stop: good labels and order) → search "Powells", pick a result by swipe + double tap → route card read as one
node ("Fastest, 0 cameras, 7 minutes, exposure Low"), Start/GPX/Share/QR reachable, ≥ 48 dp → Navigation
(maneuver banner is a polite live-region heading; Mute, Overview, End labelled) → End returns to the Plan sheet.

Fixed (with `ReadoutSemanticsTest`):
- **D1, severe:** the nav screen's ARRIVE / TIME / LEFT values were read one character at a time ("8", ":",
  "1", "2", …): `RollingText` draws a `Text` per character. It now exposes one description per value and
  `Readout` merges label + value ("Arrive, 8:12 PM").
- **D5, crash (not TalkBack):** every `geo:` VIEW intent crashed the app (`getQueryParameter` on an opaque
  URI, MainActivity). This includes Ghost Kit's routing hand-off (app-link §4). Now `geoQuery()` reads `q=`
  from the scheme-specific part.

Fixed in v0.1.22 (from the code, not re-walked on the emulator; `ReadoutSemanticsTest` covers D4):
- **D2, moderate (sighted users too):** search suggestion rows and the "Tap the map to set destination"
  banner were laid out under the full-height Plan sheet (invisible, a tap hit the sheet, TalkBack focused
  them). The sheet now drops to its minimum while a search query or a map pick is active.
- **D3, minor:** Zoom in/out, Point north and My location stayed focusable under the full sheet; they are not
  composed while the sheet is full (phone layout).
- **D4, minor:** the nav banner is one merged live heading ("250 ft, Turn right onto …, Then, …") and the
  speed / limit chips are one stop each ("Speed 0 mph", "Speed limit 20"), instead of ~8 stops.

Open:
- Note: the MapLibre surface is one focus stop with MapLibre's generic description. Long-press (drop a pin,
  add a stop) has a TalkBack action on the map, "Drop a pin at the map centre" / "Add a stop at the map
  centre". v0.1.23 put it on the Compose node, which TalkBack never offered (it focuses the MapView inside);
  v0.1.24 adds it to the MapView (`ViewCompat.addAccessibilityAction`). Verified with TalkBack 15 on the Play
  emulator 2026-12-28: map focused → TalkBack menu → Actions → "Drop a pin at the map centre" → the pin sheet
  opened ("Southwest Madison Street, Portland", Directions / Save / Mark camera).

### Needs a real phone (could not be checked on the emulator)
- What TalkBack actually says and when: real TTS wording, verbosity, earcons, timing (speech wasn't captured).
- Live-region announcements while driving: does the polite banner speak each maneuver, does the assertive
  camera/sighting alert interrupt properly, and how they interleave with Blindspot's own voice (double speech,
  ducking). Needs real GPS movement at speed.
- Real-finger gestures: swipe, double tap, explore-by-touch, two-finger sheet scroll, TalkBack and actions
  menus (injected gestures were sometimes missed or doubled).
- Haptics: alert vibration and TalkBack's own haptic feedback.
- Audio focus and ducking between TalkBack, navigation voice and media, including Bluetooth / car speakers.
- Lock screen and shade: TalkBack reading the ongoing-navigation notification and its Mute/End actions.
- TalkBack on the phone during Android Auto projection.
- Screen-off and Doze behaviour of announcements on a long drive.

## One-hour network capture (emulator, 2026-12-27)

**Result: while navigating and while idle the phone sent nothing; the app only talks to
blindspot.aricummings.com.** (PLAN M9: "traffic only to the pack server (plus OSM while editing), and none
while navigating".)

Setup: AVD `blindspot` (AOSP API 35, no Google apps), the v0.1.21 GitHub release APK (x86_64) over the
installed release with Oregon/Washington packs, emulator `-tcpdump` (all of the phone's traffic), 20:48–21:47
PST. Phases: cold start + Home idle 10 min → plan (geo: link) → navigate 11 min along SE Hawthorne with
`geo fix` every second → (Android's system_server watchdog restarted the OS at 21:12: `android.fg` blocked in
its location ListenerMultiplexer, an emulator/Android fault triggered by the fix flood, not the app) →
navigate again 8 min → End → idle 5 min. Summarised with a small pcap parser (DNS names, TLS SNI,
destinations of packets the phone sent).

| Phase | Sent by the phone |
|---|---|
| Cold start + Home idle, 10 min | 3 mDNS packets (Android), nothing else |
| Plan + navigating, 11 min | nothing |
| Navigating again, 8 min | nothing |
| After End, idle 5 min | nothing |
| Boot and the OS restart | Android: connectivitycheck.gstatic.com, www.google.com, time.android.com (+ NTP), remoteprovisioning.googleapis.com; the app: blindspot.aricummings.com only (after the restart; its update check offered 0.1.22 then) |

Not covered: OSM editing traffic (api.openstreetmap.org; exercised separately on the dev server, above) and
a pack download (blindspot.aricummings.com, the same host). The Google hosts are AOSP's own connectivity,
time and provisioning checks; the app has no Google libraries (no-GMS guard in CI), but a pcap can't attribute
packets per app.


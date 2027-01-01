# Status against the plan (2026-12-16)

Evidence: **T** = automated test, **E** = verified on the GMS-free emulator (AOSP x86_64, API 35,
no Google packages), **L** = verified live. Open items are listed at the end.

## Milestones

| | State |
|---|---|
| M0 brand, repo, CI | Done. Mark + exports in nullsector-brand, accent in packages/brand (L). Public repo, AGPL. CI: core/car-contract tests, style guard, no-GMS guard on both flavours (T) |
| M1 pipeline | Done. US-wide Valhalla 3.9.2 build measured (1 h 07 min, 16.6 GiB peak); all 50 states, DC and Puerto Rico published (52 packs: 49 from the US-wide build, Alaska/Hawaii/Puerto Rico standalone; ~77 GB) and verified against the pinned key (L); McMinnville fixture committed; hourly camera job live in the one compose (L). Alaska, Hawaii, Puerto Rico built standalone (own routing build each) |
| M2 map, regions | Done (E): offline PMTiles map, Dark/Night/Sunlight, signed resumable downloads, three-detent sheet, side panel on wide screens |
| M3 cameras | Done (E/T): parser, merge rule, clusters (5/20/50), cones, detail sheet, filters, counts, import, mark, delta refresh |
| M4 routing | Done (T/E): lazy-exclusion planner, nudges, budget relaxation by road class, unavoidable endpoints/bridge, multi-stop, order optimisation; real-Valhalla integration tests |
| M5 search, sharing | Done (T/E): FTS5, ZIP, coordinates/plus codes, reverse geocode, recents/saved, GPX in/out, links, QR, shortcuts, QS tile |
| M6 navigate | Done (T/E): own navigator (docs/spec/navigation.md), re-route caught within 150 m on real roads, TTS (any engine), speed limits, alerts, free drive, location FGS + lock-screen notification, BT offer, trips & exposure |
| M7 car display | Done (E): contract 1 module, WebSocket + pairing code + debug viewer, in-process sink, signature-guarded bound service |
| M8 polish, contribute | Mostly: states, motion, a11y semantics, OSM editing (PKCE client registered), watched areas, alternate app icon. Spanish, all strings in resources, lint clean in CI. Screenshot tests for the §9 states that aren't the map |
| M9 release | In progress: one-hour network capture done 2026-12-27 (HANDOFF.md: nothing sent while navigating or idle; the app only contacts blindspot.aricummings.com). Play app, own signing key in Play (same as GitHub), listing + declarations; **Google approved the first review on 2026-12-13** and the closed track serves the testers group (L). Tester #1 opted in; Lapboard's and Aetheris's tester groups added to the track (in review). F-Droid ready to submit after the closed test (docs/fdroid.md). v0.1.17 released 2026-12-17 (GitHub + Play alpha; 0.1.16 cleared Play review; 0.1.17 adds the :navkit/:carkit library split for Lapboard and the Ghost Kit link); v0.1.18 released 2026-12-26 (Ghost Kit sighting alerts on the route ahead, packs shared read-only with Ghost Kit); v0.1.19 released 2026-12-27 (navkit declares its own permissions and is linted in CI; sighting alert re-route fix); Lapboard pinned to v0.1.19; v0.1.20 (OSM fix: tag entities decoded before a correction, found by the dev-server round trip 2026-12-27, HANDOFF.md) v0.1.21 (TalkBack readouts, geo: crash) and v0.1.22 (TalkBack grouping, search results no longer under the sheet); the self-updater verified on every release from 0.1.1 to 0.1.6 on the emulator (E). 12 testers × 14 days not started: Play Console on 2026-12-28 shows 2 testers opted in (12 needed before the 14 days count); v0.1.24 in review on the closed track; v0.1.25 (versionCode 125: Android Auto folds the "where to" panel into one button on small car screens) uploaded to the closed track 2026-12-31, in Google review (Play Console publishing overview, 2026-12-31); v0.1.26 (versionCode 126: map-app search with categories, typos, brands, chips, recents and along-route; planning ~4x faster in the long-route bench, 345 to 40 engine calls, cancellable, route line shown early) released 2026-12-31 on GitHub and uploaded to the closed track (Play pre-review checks running). Category-by-tag search (place.cat) arrives with the next monthly pack build; v0.1.27 (versionCode 127: "City, State" resolves to the town first, search race fixes for the intermittent crash, navigation intents: Assistant and google.navigation:/geo: links plan and start guidance) released 2026-12-31, uploaded to the closed track (Play pre-review checks running) |
| M10 site | Live (L): tenant pages, admin, pack status, testers, downloads |
| M11 retire OsmAnd-DeFlock | README pointer drafted (docs/osmand-deflock-pointer.md); waiting for the closed test and Ari's go-ahead to apply it and archive the fork |

## FlockHopper parity (PLAN §10)

| # | Feature | State | Evidence |
|---|---|---|---|
| 1 | Map, zoom, compass, recenter | Done | E (store/screenshots) |
| 2 | Route / camera / cone layers | Done | E (Cameras → Layers) |
| 3 | N in view + total | Done | E (map chip) |
| 4 | Sheet with three detents / side panel | Done | E |
| 5 | Extra map styles | Done (Dark/Night/Sunlight) | E |
| 6 | Live traffic | Not shipped (Ari's open question) | — |
| 7 | OSM nodes+ways, Overpass fallback | Done (pipeline) | T (pipeline tests) |
| 8 | Live refresh | Hourly server job + 6-hour app delta | L |
| 9 | All camera fields | Done | E (detail sheet) |
| 10 | Clusters to z11, steps 5/20/50 | Done | E |
| 11 | Camera marker + ring | Done | E |
| 12 | Cones from z12 | Done | E (free drive screenshot) |
| 13 | Detail sheet, OSM links, navigate | Done | E |
| 14 | Brand/operator/source filters | Done | E |
| 15 | Coordinates (decimal, DMS, plus codes) | Done | T (NavTest) |
| 16 | ZIP lookup | Done | E (zip.sqlite live) |
| 17 | Address/place search offline | Done | E |
| 18 | Reverse geocode | Done | E |
| 19 | Search UX | Done | E |
| 20 | Fly-to by result type | Done | T (FlyToZoomTest) |
| 21 | Start/destination + swap + vias | Done | E |
| 22 | Map pick crosshair + banner | Done | E |
| 23 | Two-plus routes, privacy auto-selected | Fastest / Fewest / Balanced | T, E |
| 24 | Camera distance slider | Done | E |
| 25 | Directional zones toggle | Done | T, E |
| 26 | Block zones + road penalties | Done | T |
| 27 | Waypoint nudge fallback | Done | T |
| 28 | Maximum detour | Detour budget | T |
| 29 | Exposure rating + proximity score | Done | T |
| 30 | Custom route editing, undo ×20, 300 ms re-plan | Done | E |
| 31 | Multi-stop | Up to 10, optimise order | T |
| 32 | Long routes | No cap (cross-state needs packs of one build) | T (planner); E: Portland → Seattle across OR+WA packs in airplane mode, 1.0 s, fastest 2 cameras → fewest 0 (+14 min) |
| 33 | Route lines, markers, fit | Done | E |
| 34 | Headline, cards, % fewer | Done | E |
| 35 | Cameras on route highlighted + listed | Done | E |
| 36 | Turn-by-turn + voice | Done | E (eSpeak NG) |
| 37 | Speed limits | Done | E |
| 38 | Rerouting | Done | T, E |
| 39 | Free drive warnings | Done | T, E |
| 40 | Alerts while locked, volume | Done | E (FGS video) |
| 41 | Lock-screen notification | Done | E |
| 42 | Custom alerts | Done | T, E |
| 43 | Background / boot / BT auto start | BT offers a one-tap start (Android forbids silent background location starts); the tap opens the app into free drive | code (the same start path as the tile, E) |
| 44 | CarPlay/Android Auto | Android Auto (main screen + instrument cluster, Car App Library) and the car-display contract; CarPlay out | E: Android Auto's desktop head unit with a cluster display (store/screenshots/android-auto/): main screen whole-route overview + turn card + ETA, cluster tilted follow view; E (contract) |
| 45 | GPX export with name | Done | T |
| 46 | Open in OsmAnd / Organic Maps | GPX "Open in" (Blindspot excluded), a message when neither is installed | E (without either app installed; 0ffd81f) |
| 47 | Share links, QR | Done, plus the site's `/r` page for people without the app | T, L |
| 48 | Saved places, Home/Work, recents | Done | E |
| 49 | Shortcuts | App shortcuts + QS tile | E: tile, free-drive shortcut (cold start) and Home/Work shortcuts on the emulator; fixed a background-start crash, a cold-start crash and an ANR on the way (112cf24) |
| 50 | No accounts or analytics | Done; no-GMS guard | T |
| 51 | Pattern of life | Trips & exposure (encrypted) | E |
| 52 | Offline maps | Everything | E |
| 53 | OSM add/fix/delete | Done; queued offline; client registered | code (not yet exercised against OSM) |
| 54 | Watched areas + change log | Done; asks for notifications when you start watching, a banner (to the app's notification settings) when they're off | E: watched a saved place, marked a camera within 1 mi → change log "Added" and the notification "1 new camera" |
| 55 | Explainers | Learn screen + site /learn | E, L |
| 56 | ZIP cameras within 10 mi | Done | E |
| 57 | State and city pages | Site | L |
| 58 | Error boundary, retry | Crash screen, retries | E |
| 59–61 | Not copied | — | — |

## Open

- TalkBack: walked plan → navigate → end with TalkBack 15 on the Play emulator on 2026-12-27 (HANDOFF.md); fixed per-character readouts and the geo: crash (v0.1.21), search rows under the full sheet, covered map controls and ungrouped banner/speed chips (v0.1.22); what needs a real phone is listed in HANDOFF.md.
- A TalkBack walk-through on a device (an emulator audit found no unlabelled controls; segmented buttons and Learn's links raised to 48 dp). Every screenshot-tested state also passes Google's Accessibility Test Framework (Roborazzi's ATF check under Robolectric, failing on warnings; `A11yProbeTest` proves the check still bites). It found, and 2026-12-16 fixed: the From/To fields said "Tap to change" on top of TalkBack's own action (now an action label "change", and "remove stop" on long press for vias), and every region row's button read just "Pause"/"Download" (now "Pause Oregon" etc.).
- Screenshot tests (Roborazzi on Robolectric, `app/src/test/.../StatesScreenshotTest.kt`, PNGs in `app/src/test/screenshots`, verified in CI): onboarding's three steps, no pack (en, es), offline chip + mixed builds + location denied banners, planning, no route, missing region, over budget (en, es), unavoidable cameras, waiting for GPS + no TTS with the maneuver banner (en, es, 200% font), arrived, downloading / waiting / failed / offline / mixed builds on Regions, crash, empty recents, trips and marks; each also asserts its copy and 48 dp actions. Not covered: anything drawn by MapLibre (the map itself, the no-pack region outline, unavoidable cameras on the map, the route lines), which doesn't render under Robolectric; whole screens that open the SQLCipher database or WorkManager (Trips, Cameras, Regions, Home) are covered through their state composables, not end to end. Found by them, and fixed in 34543ab: the EXTRA readout clipped "+200%" (the readouts now wrap); no-route reasons came from :core in English (now app strings, es too); Home's no-pack button never showed the size (it now reads the server index).
- Ghost Kit's feed: public since 2026-12-17 (`0xnullsect0r/ghost-kit-research` on GitHub) and wired into the live camera job (`BLINDSPOT_GHOSTKIT_FEED`, no token); still empty, so the cameras are OSM's alone until it fills.
- Live traffic (#6): not shipped, by the plan's default (no free, private, keyless source); Ari can approve an opt-in provider.
- Pixel (LineageOS + microG) run: verified on a GMS-free emulator only so far.

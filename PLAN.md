# PLAN: Blindspot, an offline, camera-avoiding route planner for Android

Status: **approved by Ari 2026-12-12; building.**

| | |
|---|---|
| Name | **Blindspot** (Ari, 2026-12-12) |
| Slug | `blindspot` |
| Package | `dev.nullsect0r.blindspot` |
| Site | `blindspot.aricummings.com` |
| Accent | signal green, `#2FB36A` / `#6BD69A` (§8) |

Planner: route-planner thread. Last update 2026-12-12 22:50 (Ari's update: full FlockHopper parity, polish, accent, site). Builders start here.

## 1. Goal

A from-scratch, open-source, completely free Android app that plans driving routes around automated licence-plate readers (Flock and other ALPRs).

- It reaches **full feature parity with FlockHopper**, including the paid "Pro" features of its iPhone and Android apps (all free here), and then goes beyond it (§10).
- The routing, the map, search and navigation **all run on the phone and work offline**.
- It replaces Ari's OsmAnd-DeFlock fork (`0xnullsect0r/OsmAnd-DeFlock`). That fork is archived after Blindspot reaches the closed test.

Hard requirements:

- **No Google Play Services for anything.** It must work fully on Ari's Pixel running LineageOS with microG, and on a phone with no Google software at all. A CI guard enforces this (§13 M0).
- **Fully offline after a region download.** In airplane mode with GPS on, you can search, plan, compare, navigate and get alerts.
  - The network is used only to download region packs, refresh camera data and (optionally) edit OSM.
  - Packs and camera data come only from Ari's own server (§6).
- **Your location never leaves the phone.**
  - No telemetry, analytics, crash SDKs, ads or API keys.
  - Downloads are by region, never by position.
- **Super polished** UI, motion, empty and error states, offline behaviour and accessibility (§8, §9). It should look deliberately unlike OsmAnd/OSM apps.
- Ships to a **Google Play closed test** (its own Google Group) and as a signed APK on GitHub releases.
- Gets **`blindspot.aricummings.com`** in the unified site, with an admin page and a logo in the shared family (§12).
- Camera data comes from **DeFlock/OSM**, **Ghost Kit's feed** and the user's own marks (§5).
- The **car display** is a separate component. This app only exposes a stable interface for it (§11).

Out of scope: iOS, CarPlay and Android Auto (they need GMS/Apple; the car-display contract replaces them), walking and cycling profiles, in-app BLE/Wi-Fi camera detection (that is Ghost Kit's), accounts and payments.

## 2. Prior art

| Project | What it is | What we take |
|---|---|---|
| **FlockHopper** (dontgetflocked.com; MIT web repo `flockhopperdev/FlockHopper`, snapshot 2026-02; live iPhone app 2.1.1 and Android 2.0 beta `com.dontgetflocked.flockhopper` with a paid Pro tier) | Server-side GraphHopper with a custom model per request: block zones 1.6× the camera distance, penalty zones 2.5×, 70° cones, waypoint-nudge fallback. Compares a Direct route with a Privacy route | Everything in §10, but done on the device |
| OsmAnd-DeFlock (Ari's fork) | Overpass → a `.deflock` file per region, wedges 60 m / ±30°, whole-way exclusion, relaxes road classes when the detour gets too long | Road-class relaxation, applied per edge instead of per way |
| TRAMES (`KaraZajac/TRAMES`, GPLv3) | Offline OsmAnd fork with wedges baked in at build time, plus a 50-state exposure study | Proof that offline works; tuning data |
| deflock-data (`flockhopper3/deflock-data`, MIT) | Hourly US+CA ALPR GeoJSON | One pipeline source, used server-side only |

Known FlockHopper complaints that Blindspot fixes on purpose:

- **Absurd detours** (CBS12: 48.6 mi became 158.4 mi). Blindspot has a detour budget and a Balanced option.
- **Rerouting failed after missed turns.** Blindspot reroutes on the device, and simulated drives test it.
- **Needs a connection.** Blindspot is fully offline.
- **300-mile cap.** Blindspot has none.
- **Location is sent to servers.** Blindspot sends nothing.
- **Android permissions rated high-risk.** Blindspot asks for minimal permissions, each explained when it is needed.

## 3. Fixed decisions

| Area | Decision | Why |
|---|---|---|
| Platform | Android only: Kotlin, Jetpack Compose, minSdk 29, compile/target 36, JVM 17 | Same as Lapboard |
| Package | `dev.nullsect0r.blindspot` | Lapboard's `dev.nullsect0r.*` style |
| Flavours | `github` (APK plus in-app self-updater, the same contract as Lapboard `docs/spec/updates.md`) and `play` (AAB). One key and one applicationId, so either can update the other | Lapboard `docs/spec/play.md`. **The play flavour has no Google libraries**: no Play Core and no in-app updates. "Check for updates" opens the listing |
| Map | MapLibre Native Android (BSD-2), the same version as Lapboard | No key, no telemetry |
| Basemap | Protomaps basemap **PMTiles**, one file per region, extracted from the daily planet build | Offline single file; ODbL data |
| Routing | **Valhalla on the device** through `Rallista/valhalla-mobile` (MIT, Maven Central), auto costing, tiles pre-built on the server | The only maintained engine with Android bindings and per-request `exclude_polygons`. GraphHopper dropped Android; OSRM has no per-request penalties |
| Turn-by-turn | **Ferrostar** (BSD-3) core plus Compose UI, with a custom route provider that calls local Valhalla, restyled to §8 | Maintained, reads Valhalla responses, accepts any location provider |
| Location | `LocationManager`: AOSP `FUSED_PROVIDER` when present, else `GPS_PROVIDER`, wrapped as a Ferrostar `LocationProvider` | No GMS |
| Voice | Android `TextToSpeech` with the phone's engine (RHVoice or eSpeak NG on de-Googled phones). Onboarding links RHVoice on F-Droid if no engine is installed | No GMS |
| Search | Offline **SQLite FTS5 index per region** from the pipeline, plus an offline US ZIP table, coordinate parsing, and `geo:`/share intents | Offline and private |
| Storage | Packs in `getExternalFilesDir` (no storage permission). Settings in DataStore; places, history, trips and exposure log in Room (SQLCipher-encrypted, key in Android Keystore) | |
| Licence | **AGPL-3.0**, like Lapboard and the site. A third-party notices screen in the app | Dependencies are MIT/BSD/Apache; ODbL data with attribution |
| Repo | `0xnullsect0r/blindspot` (public), created from `~/Projects/route-planner` | |

## 4. Camera avoidance

**Camera model** (`core`, pure Kotlin):

`Camera(id, lat, lon, directions: List<Deg>?, fovDeg, rangeM, brand, operator, model, zone, mount, ref, startDate, source, confidence, lastSeen, verified)`

- **Known direction:** a wedge whose length is the user's **camera distance** (FlockHopper's slider: 30–500 ft in 10 ft steps, default 75 m), with a 70° cone and a 15 m disc around the pole. One wedge per direction (`direction=0;180`).
- **No direction:** a disc of the camera distance.
- **Directional zones** switch (default on, as in FlockHopper). When it is off, every camera is a full disc.
- An ALPR reads any car inside its view, so a wedge applies to both travel directions.

**Planner** (`core/avoid/AvoidancePlanner`), a lazy-exclusion loop so Valhalla never receives thousands of polygons:

1. Route **Fastest** with no exclusions.
2. Find the cameras whose zones the route crosses, using an on-device R-tree and segment/wedge intersection.
3. Add those zones to `exclude_polygons` and route again. Repeat until the route crosses no camera zone, 8 rounds have run, or the route stops changing.
4. **Waypoint nudge fallback** (FlockHopper's). For each camera still on the route, try detour waypoints placed sideways at 300, 500 and 800 m, at most 15 tries.
5. **No route.** If the blocker is a camera at the start, at the destination, or on the only bridge, drop the exclusion nearest the failing end, mark that camera **unavoidable**, and continue.
6. **Detour budget** (setting; default at most +30% time and at most +20 min over Fastest; "No limit" is allowed). When over budget, re-admit cameras on motorway/trunk roads first, then primary, then secondary, until the route fits. Done per edge.
7. **Return up to three options:**
   - **Fastest**
   - **Fewest cameras**
   - **Balanced**: the best `time + 120 s × cameras` among Valhalla alternates and partially relaxed results, shown only if it differs from the other two.

   The default selection is Fewest cameras when it is within budget, else Balanced.

**Scoring and exposure.** Each route gets:

- a camera count;
- an **exposure rating** (FlockHopper's bands: 0 Low, 1–2 Medium, 3–5 High, 6+ Extreme);
- a proximity-weighted penalty, `800 × (1 − d/150 m)` per camera (FlockHopper's formula, for parity in comparisons);
- the list of unavoidable cameras by street.

**Other rules:**

- **Multi-stop:** up to 10 stops. Each leg goes through the planner and the results join. An "optimise order" option is available.
- **Long routes:** no distance cap. Cross-state routing works when the packs for every state along the way are installed (§6), and the planner says which pack is missing.
- **While driving:** leaving the route triggers a re-route with the same planner from the current fix.

**Performance:** ≤ 3 s for a 60 km plan and ≤ 10 s for 500 km, on a Pixel 7-class phone. Progress shows by stage ("Finding fastest", "Avoiding 7 cameras", "Checking detour").

## 5. Camera data

**Normalised file:** `cameras.geojson`, specified in `docs/spec/camera-feed.md`. It is Point features with these properties:

`id` (source-prefixed: `osm:node/123`, `gk:…`, `user:…`), `directions`, `fov`, `brand`, `operator`, `model`, `zone`, `mount`, `ref`, `start_date`, `source` (`osm|ghostkit|user`), `confidence` (0–1), `last_seen`, `verified`.

| Source | How it arrives | Notes |
|---|---|---|
| DeFlock / OSM | In the pack; refreshed **hourly** server-side from deflock-data, with Overpass as fallback. The app pulls a small delta | Tags read: `man_made=surveillance` + `surveillance:type=ALPR`, on nodes and ways (ways reduced to their centroid); `direction`/`camera:direction`; `brand`/`manufacturer`/`operator`/`model` and their `surveillance:*` forms; `surveillance:zone`, `camera:mount`, `ref`, `start_date`. ODbL attribution in the app and on the site |
| Ghost Kit | The pipeline pulls Ghost Kit's published feed (same schema, or an adapter) and merges it. Users can also import a feed file in the app | Coordinated through Aetheris (§14). A fixture feed tests this path until Ghost Kit publishes |
| User | Long-press the map → "Mark camera here", with a direction dial. Stored on the phone, exportable as a feed. Optional **submit to OSM** (§10) | |

**Merge rule:** two cameras within 20 m whose directions agree within 30° are the same camera. OSM wins on position; the directions are unioned. The detail sheet lists every source.

**Refresh:**

- Camera deltas (`cameras-<region>.delta.json.gz`, a few KB) are fetched when the app opens and every 6 h in the background through WorkManager. The schedule is configurable, and refresh is allowed on mobile data by default because the files are tiny.
- The full pack refreshes monthly or on request.

## 6. Region packs and the pipeline

A region is a US state (Geofabrik boundaries). A pack is:

```
<region>/manifest.json         build id, date, osm timestamp, bbox, sha256 + size per file; Ed25519-signed
<region>/valhalla.tar          Valhalla tiles covering the state bbox + 10 km margin
<region>/basemap.pmtiles       Protomaps basemap extract
<region>/search.sqlite         FTS5: places, streets, addresses, POIs, admin areas; + reverse-geocode table
<region>/cameras.geojson.gz    normalised cameras
```

Plus one shared file, `us/zip.sqlite`: Census ZCTA centroids (public domain), installed with any pack.

**One routing build for the whole US.** Valhalla tile IDs are only consistent within one build, so the pipeline builds **one US-wide tileset** and cuts each state's pack from it by tile. Packs from the same build id can be combined for cross-state routes. The app updates installed packs together and warns if build ids are mixed.

**Pipeline** (`pipeline/`, Docker):

1. Geofabrik US PBF.
2. `valhalla_build_tiles`.
3. Per-state tile cut.
4. `pmtiles extract` from the Protomaps daily build.
5. Search index (osmium plus a Python indexer).
6. Cameras.
7. Manifests, signed with Ed25519 (the app pins the public key and checks every sha256).

**Where it runs:**

- The **monthly full build** is heavy: a US Valhalla build needs roughly 32 GB of RAM and hours. It runs on a build host (AriPC by default) and rsyncs the result to the Web host. M1 measures the real cost first.
- The **hourly camera job** is light. It runs as a small `blindspot-cameras` job container in the one compose (§12).

**Hosting** (Aetheris, 2026-12-12):

- Static files on Ari's web server under `/srv/downloads/blindspot/packs/`, served at `blindspot.aricummings.com/downloads/blindspot/packs/` by the unified stack's downloads surface (public files, range requests).
- The pack server URL can be changed in the app (Settings → Advanced) for anyone who self-hosts.
- No routing, search or tile *services* are run, which matches Ari's rule.

**Rollout and retention:**

- **Oregon first**, then other states one at a time.
- Check the Web host's disk space and bandwidth before going past about 5 states. All 50 states is about 17 GB per build.
- Keep the latest build plus one previous build.

## 7. App structure

```
apps/android/
  app/               Compose UI, navigation, DI (Hilt), flavours github | play
  core/              pure Kotlin: Camera, geometry (wedges, R-tree), AvoidancePlanner, scoring, feed merge
  engine-valhalla/   valhalla-mobile wrapper: route(request, excludePolygons, waypoints) → RouteResult
  packs/             manifest verify, resumable downloads (WorkManager), storage, updates, deltas
  search/            FTS5, ZIP, coordinates, reverse geocode, geo:/share intents
  nav/               Ferrostar, location provider, TTS, alerts, foreground service, free drive
  osm/               OSM OAuth2 (browser + PKCE, no GMS), changesets for camera add/fix/delete
  car-contract/      §11
pipeline/            pack builder + camera job (+ tests on a small extract)
docs/spec/           avoidance, camera-feed, packs, ui, motion, states, a11y, car-display, osm, play, updates
store/               Play listing text, screenshots, feature graphic
```

**Screens:**

- **Map** (home): search, saved places and recents in the bottom sheet.
- **Plan**: from, via and to; options; camera list; exposure.
- **Custom route**: edit the route with waypoints.
- **Navigate**
- **Free drive**
- **Regions**
- **Cameras**: layers, filters, sources, import, my marks, watched areas, change log.
- **Trips and exposure**: the pattern-of-life log.
- **Learn**: ALPR explainers.
- **Settings**

## 8. Design: house style, accent, map, logo

**House style.** From aricummings.com `design-system/shared/MASTER.md` and `packages/brand/tokens.css`, adapted for native the way Lapboard's Android app is:

- Dark only.
- **IBM Plex Mono** for numbers, labels, headings and maneuver distances; **IBM Plex Sans** for body text. Both bundled.
- Shared neutrals: ink `#070907`, raised `#0D100D`, bone text.
- 0 radius, 1px borders. No shadows, glow or gradients.
- 4 dp spacing scale; touch targets ≥ 48 dp.
- One accent.
- Compose theme tokens are generated from `packages/brand/tokens.json`. A CI grep fails any colour, font or radius defined outside `ui/theme`.

**Accent: signal green, `--accent #2FB36A` / `--accent-bright #6BD69A`.**

| Measure | Value |
|---|---|
| Ink on the fill | 7.4:1 |
| Bright on ground | 11.1:1 |
| Bright on raised | 10.7:1 |
| Hue | 147° |
| Nearest existing accent | Enclave teal, 184° |

> **Why green, one line:** green means "clear road", so it marks the camera-free route and the go actions, and it is the only open hue that is clearly apart from teal Enclave, red-orange MultiForge, yellow Slate Rain, blue Aetheris, dark-blue Lapboard and violet INIS. Magenta/rose was rejected because it sits too close to the red-orange camera-danger colour on the map.

**Cameras** use the shared `--danger #E5705C`. They are always drawn as a wedge or disc **plus** an icon, never by colour alone. An unchosen route is a bone dashed line.

**Map styles.** Custom Protomaps flavours built from the tokens:

- **Dark** (default)
- **Night**: dimmer, for night driving
- **Sunlight**: high-contrast, lighter roads for glare. This is still the house ground.

**UI/UX Pro Max** (run 2026-12-12: `"navigation map app driving privacy dark"`, variance 3, motion 3, density 5):

- Its palette and fonts (Swiss/Inter/SaaS blue) are overridden by the house style, as in Lapboard `design.md`.
- **Kept:**
  - minimal Swiss structure, low variance and low motion;
  - its accessibility rules: 4.5:1 contrast, visible focus, labelled icon controls, reduced motion, never colour alone;
  - its Compose rules: theme tokens, `AnimatedVisibility` in the UI layer, no animation in ViewModels, navigation events via a Channel.
- Builders re-run it with `--stack jetpack-compose` per component and log what they used or rejected in `docs/spec/ui.md`.

**Logo.** A mark in the nullsector-brand family (`~/nullsector-brand/STYLE.md`):

- 32-unit grid with Lapboard's lean (`x' = x − 0.225·(y − 6)`), flat square-cornered polygons, at most three tones.
- **Concept:** a camera's cone (a bone wedge) with the slanted route bar in `--accent` passing through the blind spot behind it, a ≥ 2-unit gap, and a short `--accent-bright` third bar. It must still read at 16 px.
- Added to `tools/marks.py` and to `PROJECTS.md`.
- One mark provides every icon: `logo.svg`, `maskable.svg`, the Android adaptive icon (foreground plus a monochrome themed layer, 108 dp viewport, Lapboard placement), `play-icon-512.png`, the feature graphic (`templates/banner.py`) and the site favicon set (`brand-icons.sh`).

**Alternate app icon (Ari, 2026-12-12).** Settings → Appearance → App icon offers:

- **Blindspot** (default): the mark above, adaptive icon with a monochrome themed layer (Android 13+ themed icons).
- **Line**: a monochrome line-style version of the mark drawn like the Arcticons icon pack (white 1-unit strokes, round caps, transparent ground, no fill) so it sits with Ari's Arcticons home screen. It also carries a monochrome layer.

Switching uses `activity-alias` entries for the launcher activity (one enabled at a time, `PackageManager.setComponentEnabledSetting` with `DONT_KILL_APP`). Both aliases ship in both flavours; nothing Play-specific is involved, and the main activity keeps every deep-link intent filter, so links and shortcuts work whichever icon is on. Verified on an emulator (launcher shows the chosen icon; themed icons on).

## 9. Polish specification (Ari: "super polished")

**Motion** (`docs/spec/motion.md`):

- Durations by size: 120 ms for small changes, 200 ms for sheets and banners, 300 ms for camera/map transitions. Ease-out entering, ease-in leaving, spring for the sheet detents.
- Route options draw along their path (300 ms). Switching options cross-fades the lines and animates the numbers by rolling digits in Plex Mono.
- The camera alert slides from the top. Maneuver changes shift the banner, never jump.
- Haptics on route choice, waypoint drop and alert.
- Everything respects the system "remove animations" setting: instant, with no information lost.

**States.** Every screen has a designed state for each case below, each with copy, an icon and one clear action. Compose screenshot tests cover all of them.

| State | What the user sees |
|---|---|
| First run | 3-step onboarding: what it does, location permission (explained at the moment it is needed), download your region (Oregon is suggested from the device locale only, never from GPS) |
| No pack for this area | Map placeholder with the region outline and "Download Oregon · 350 MB" |
| Downloading | Per-file progress, pause/resume, survives an app kill |
| Offline | A quiet "Offline: everything still works" chip; only refresh and OSM editing are disabled, each saying so |
| No GPS fix | "Waiting for GPS" with satellites in view and the last-known position; planning still works from a picked start |
| Location denied | Plan by search or map tap; a link to settings |
| No route | The reason (e.g. "the destination is inside a camera zone"); offers Fastest or a different budget |
| Unavoidable cameras | Listed by street with distance; shown on the map |
| Over budget | "Fewest cameras adds 48 min; showing Balanced" plus a toggle |
| Pack outdated / mixed builds | Banner with Update all |
| No TTS engine | Banner with a link to RHVoice on F-Droid; visual guidance continues |
| Error / crash | Recoverable screen; a local crash log (never uploaded) can be exported from Settings |

**Offline behaviour matrix:** a table in `docs/spec/states.md` covering each feature × online / offline / no-pack. It is tested in airplane mode as part of acceptance.

**Accessibility** (`docs/spec/a11y.md`):

- The whole plan → navigate flow works with **TalkBack**: labelled controls, route options read as "Fewest cameras, 0 cameras, 24 minutes, 6 minutes longer", and the map has a list alternative for cameras and the route.
- Font scale up to 200% without clipping. The maneuver banner text is ≥ 40 sp and stays legible at 200%.
- Contrast is ≥ 4.5:1 everywhere and checked in tests. Touch targets are ≥ 48 dp.
- Information never depends on colour alone. Alerts are spoken, written and haptic.
- Switch Access and keyboard navigation work.
- Strings live in resources: English for v1, Spanish in M8.

## 10. FlockHopper parity checklist (audited 2026-12-12)

The audit covered the web repo snapshot plus the live site and the iPhone/Android listings. **[Pro]** marks features that are paid in FlockHopper; all are free in Blindspot. Every row must be ticked off with a test or a screenshot before M9.

### Map and layers

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 1 | Map with zoom controls | Offline vector map, zoom 0–19 (3–16 at the pack's detail level), zoom buttons plus compass and recenter | M2 |
| 2 | Route and camera layers that can be toggled | The same, plus a toggle for camera cones | M3 |
| 3 | "N in view" and total camera count | Chip on the map | M3 |
| 4 | Desktop side panel; mobile bottom sheet (minimised / peek / full) with route preview | Bottom sheet with three detents; side panel on tablets and landscape | M2 |
| 5 | [Pro] Extra map styles | Dark / Night / Sunlight (§8) | M8 |
| 6 | [Pro] Live traffic (TomTom) | **Open question for Ari (§15 Q4).** There is no free, keyless, private traffic source. The default plan: a `TrafficProvider` interface, off, with no provider shipped | — |

### Camera data and display

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 7 | OSM ALPR nodes and ways, three Overpass fallbacks | The same, in the server pipeline, plus deflock-data | M1 |
| 8 | 140K+ cameras, live refresh every few minutes [Pro on iPhone] | Hourly server refresh, app delta at open and every 6 h | M3 |
| 9 | Fields: operator, brand, model, direction plus cardinal, zone, mount, ref, start date | All of them, plus source, confidence and last seen | M3 |
| 10 | Clusters up to zoom 11, colour/size steps at 5/20/50, tap to zoom | The same | M3 |
| 11 | Camera marker with a "REC" pulse | Danger marker plus icon. The pulse is a subtle static ring, because the house style has no glow | M3 |
| 12 | 70° cones from zoom 12 | Cones drawn at the user's camera distance | M3 |
| 13 | Popup showing details, coordinates and "View OSM" | Detail sheet: all fields, sources, copy coordinates, View on OSM, Edit on OSM, Navigate around / to | M3 |
| 14 | Operator/brand filters (hidden in FlockHopper) | Shown: filter by brand, operator and source | M3 |

### Search

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 15 | GPS coordinate input | Decimal, DMS and plus-codes | M5 |
| 16 | ZIP code lookup | Offline ZCTA table | M5 |
| 17 | Address and place search (LocationIQ, then Photon) | Offline FTS5 per pack, ranked by distance | M5 |
| 18 | Reverse geocode for map picks and drags | Offline nearest address or street | M5 |
| 19 | Search on Enter, keyboard navigation, clear button, "Use my location", "Choose on map" | The same; Search key on the IME | M5 |
| 20 | Fly-to zoom by result type (city 11, state 7, ZIP 13, else 15) | The same | M5 |

### Route planning

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 21 | Start/destination with a swap button | The same, plus via stops | M4 |
| 22 | Map-pick crosshair and "Tap to set" banner | The same | M4 |
| 23 | Direct and Privacy routes, Privacy auto-selected | Fastest / Fewest cameras / Balanced (§4) | M4 |
| 24 | Camera distance slider, 30–500 ft, default 75 m | The same, on the Plan sheet | M4 |
| 25 | Directional zones toggle (default on) | The same | M4 |
| 26 | Block/penalty zones and road penalties (service, track) | Exclusion loop, plus a costing penalty for service and track roads | M4 |
| 27 | Waypoint-nudge fallback at 300/500/800 m, up to 15 tries | The same (§4 step 4) | M4 |
| 28 | Maximum detour | Detour budget, time plus percent | M4 |
| 29 | Exposure rating Low/Medium/High/Extreme; proximity-weighted score | The same | M4 |
| 30 | Custom route: add waypoints by tap, drag, "Via" list, undo ×20, Clear All, recalculate after 300 ms, live camera/distance/time changes | The same, plus long-press to delete and haptics | M4 |
| 31 | [Pro] Multi-stop | Up to 10 stops, optimise order | M4 |
| 32 | [Pro] Long routes (the web version is capped at 300 mi) | No cap; packs for every state on the way | M4 |

### Route display

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 33 | Two coloured route lines, start/end markers, fit to bounds | Three options, the chosen one in accent green | M4 |
| 34 | "N cameras will scan your plates" headline; cards with distance, time, +% and cameras; "X% fewer cameras" banner; Start over | The same in house style, with rolling numbers | M4 |
| 35 | (Missing in FlockHopper) cameras on the route are not highlighted | **Beyond:** cameras on the chosen route are highlighted and listed | M4 |

### Navigation and alerts

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 36 | Turn-by-turn with voice | Ferrostar plus TTS, offline | M6 |
| 37 | Speed limits | From OSM `maxspeed` via Valhalla, plus a current-speed readout | M6 |
| 38 | Rerouting | On-device reroute through the planner | M6 |
| 39 | Free Drive camera warnings with no route | Free drive mode | M6 |
| 40 | Alerts while locked, with a volume slider | Foreground service, alerts on the lock screen, separate alert volume | M6 |
| 41 | Lock-screen rows and Live Activity (iPhone) | Ongoing navigation notification with the next maneuver and the next camera | M6 |
| 42 | [Pro] Custom alerts | Alert distances, sounds, per-brand on/off, quiet hours | M6 |
| 43 | Background location; start on boot (Android) | The same, plus **beyond:** auto-start free drive when a chosen car Bluetooth device connects | M6 |
| 44 | CarPlay and Android Auto | Car-display contract (§11) | M7 |

### Export, share and saved places

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 45 | GPX export with a name dialog: track, route points per instruction, start/end waypoints | The same, file `blindspot-<name>-<timestamp>.gpx`, through the system share sheet | M5 |
| 46 | "Open in OsmAnd / Organic Maps" | Opens with a GPX intent | M5 |
| 47 | Share | Share a route as a `blindspot://` link or a QR code that opens offline; share a camera | M5 |
| 48 | Saved places, Home/Work, favourites [app] | The same, plus recents | M5 |
| 49 | Siri Shortcuts | App shortcuts (Home, Work, Free drive) and a Quick Settings tile | M5 |

### Privacy, trips and contributing

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 50 | No accounts or analytics | The same, and the location never leaves the phone (FlockHopper sends it to its server) | all |
| 51 | [Pro] Pattern of life: on-device log of when and where cameras recorded you | Trips & exposure: an encrypted on-device log of each drive's cameras, a map and timeline, auto-delete after N days (default 90), export and delete-all | M6 |
| 52 | [Pro] Offline maps | Everything is offline | M2 |
| 53 | iPhone: add, fix or delete cameras on OSM via OSM sign-in | OSM OAuth2 in the browser, then add/fix/delete with DeFlock-compatible tags, changeset comment "#deflock via Blindspot". Queued while offline | M8 |
| 54 | Watched areas and camera change log | Watched areas with a notification when a camera is added or removed there (diffed locally from the deltas) | M8 |

### Information and other

| # | FlockHopper feature | Blindspot | MS |
|---|---|---|---|
| 55 | Explainers: what ALPRs are, documented abuses, effectiveness, cities fighting back, take action, community resources | **Learn** screen in the app (offline, sourced) plus the site pages (§12) | M8, M10 |
| 56 | ZIP lookup: cameras within 10 mi | In the app (offline), and on the site from the server's camera files | M5, M10 |
| 57 | State and city pages | Site: one page per state with camera counts and brands, generated from the camera files | M10 |
| 58 | Error boundary, loading watchdog, retry | §9 states | M8 |
| 59 | Paid Pro tier and tips | **Not copied:** everything is free. The site links to Ari's existing support link if Ari wants one (§15 Q5) | — |
| 60 | Public routing API for DeFlock | **Not copied:** there is no server routing by design. The pipeline's camera files are public and documented | — |
| 61 | Web planner, PWA, iPhone/Mac/Vision Pro apps | **Not copied:** Android only. The site is informational. A web planner would need self-hosted routing, which Ari ruled out | — |

### Beyond FlockHopper

- Fully offline routing, search and navigation, so no server ever sees the location.
- A detour budget and the Balanced option, against FlockHopper's absurd detours.
- Unavoidable cameras listed by street.
- Three camera sources (OSM, Ghost Kit, the user's own marks), with confidence values and a merge rule.
- Mark a camera offline and submit it later.
- Car display over Wi-Fi or a plugged-in screen, without GMS (§11).
- Car-Bluetooth auto start.
- Quick Settings tile.
- Route links and QR codes that open offline.
- GPX import as well as export.
- A Sunlight map style.
- A full TalkBack flow and 200% font scale.
- Encrypted local storage.
- Simulated-drive reroute tests.
- Reproducible, F-Droid-ready build (submission after the closed test).

## 11. Car display: interface boundary only

**Android Auto is in (Ari, 2026-12-13; it reverses the earlier "out").** The app has a Car App Library navigation
app (`car/auto/`, AndroidX `androidx.car.app`, no Google Play services in the APK):

- **Main car screen:** Blindspot's own map drawn on the car's surface (a virtual display hosting the phone's map
  component): the whole route with its cameras while navigating, your position otherwise; the car's turn card
  and arrival estimate from the navigator; End and Mute; before a trip Home, Work and Free drive (planned on the
  phone, around cameras). Camera alerts also appear as car alerts.
- **Instrument cluster** (`FEATURE_CLUSTER`; e.g. Ari's 2026 Yukon AT4, whose cluster shows a full map for apps
  that offer one): the same map as a driver's view, heading-up and tilted 60° with the car low, the route and
  cameras, and the car's turn card.
- **Every car:** the trip goes to `NavigationManager`, so cars without a cluster map still show next-turn and
  distance on the cluster or head-up display.
- Blindspot's own interface on the car in the app's style (banner, alerts, trip bar, controls drawn on the map
  surface; taps forwarded as touches), drag/pinch/zoom/recenter/overview, search from the car (Android Auto's
  search screen: dictation any time, keyboard parked), route preview with options, saved places by name, voice
  ("navigate to … with Blindspot"). The only Android Auto control is its required app icon.
- Sideloaded builds need Android Auto's developer setting "Unknown sources"; the Play build needs Google's
  car-app review.

CarPlay stays out. The **separate car-display component** below (Wi-Fi tablet/head unit) stays as well.
Blindspot publishes navigation state and accepts commands.

The `car-contract` module and `docs/spec/car-display.md` are versioned (`contract: 1`).

**State** (`NavState`), pushed at 1–5 Hz and on every change:

- mode: `idle | preview | navigating | freedrive | arrived`;
- the next maneuver (type, modifier, distance in m, street, exit) and the one after it;
- lanes;
- remaining distance and time, ETA;
- speed and speed limit;
- position and bearing;
- the route polyline (polyline6, sent once per route);
- upcoming camera alerts (distance, brand, unavoidable);
- mute state.

**Commands:** `mute`, `unmute`, `recenter`, `cancelRoute`, `nextOption`, `startNavigation`, `startFreeDrive`.

**Transports**, all carrying the same JSON:

1. **Local WebSocket**, the **primary transport**. Aetheris's default is a tablet or head unit on Wi-Fi; Ari confirms. It is off until a display is paired with a one-time code, and it binds only to the hotspot/LAN interface.
2. **In-process `CarDisplaySink`**, e.g. for the Presentation API on a USB-C/HDMI screen.
3. A **bound service** `dev.nullsect0r.blindspot.CAR_DISPLAY` (AIDL), behind a signature-level permission, for a separate APK.

A **debug viewer** web page served on the WebSocket transport proves the contract end to end. The car-display agent builds the real component against the spec.

## 12. Website: blindspot.aricummings.com in the unified system

The site follows `~/aricummings.com/docs/unification.md` (the "PLAN" there; it has no root `PLAN.md`), `design-system/shared/MASTER.md` and the standing new-project rule. It is one compose (project `deploy`), one admin and one design system. The template is how **INIS Online** was added: commits `9d35256` (brand), `02e8a7d` (tenant), `c0133f9` (admin) and `dbe35f0` (compose).

**Brand (lands first, M0):**

- `packages/brand/tokens.css`: `--accent-blindspot: #2FB36A; --accent-blindspot-bright: #6BD69A;` and `[data-project="blindspot"] { --accent: …; --accent-bright: …; }`.
- `scripts/tokens.mjs` → `tokens.json`; `projects.ts`; `cross-nav.tsx`; `brand.css`.
- `design-system/shared/MASTER.md`: the accent table row with measured ratios (CI re-measures).
- nullsector-brand: `STYLE.md` colour table, `PROJECTS.md` section, the mark in `tools/marks.py`, all exports.

**Tenant (`apps/projects-web/src/tenants/blindspot/`):**

- `site.ts`, `index.tsx`, `pages.tsx`, `content.json`, `downloads.ts`, `legal.tsx`.
- Register it in `tenants/index.ts` and `routes.ts`; add tests (`blindspot-downloads.test.ts`, routes, seed).
- Pages, in the house page pattern:
  - `/`: hero with the mark, name, tagline "Drive around the cameras.", the facts line `ANDROID · OFFLINE · FREE · AGPL-3.0`, and two actions (Join the test filled, GitHub outlined). Then: what it is → numbered feature rows → screens → action box → platforms table → FAQ (all open) → credits (OSM/ODbL, DeFlock, Valhalla, MapLibre, Ferrostar, Protomaps).
  - `/test`: TesterForm.
  - `/download`: GitHub releases.
  - `/privacy`: "nothing leaves your phone", plus the data-safety text.
  - `/learn`: FlockHopper-parity explainers, sourced (#55).
  - `/cameras`: ZIP lookup (#56), plus `/cameras/<state>` pages (#57), built from the camera files.
  - `/delete-account`: says there are no accounts (Play requires the page).
  - `/healthz`.

**API (`apps/api`):**

- `Platform/Env.cs` `KnownTenants`, plus `PROJECTS_SITES` in `deploy/compose.yml` (the projects-surface host allowlist).
- `Features/Testers/TesterProjects.cs`: `blindspot`, android, the Play opt-in and listing URLs for `dev.nullsect0r.blindspot`.
- `Features/Releases/ReleaseModel.cs`: GitHub releases from `0xnullsect0r/blindspot`.
- `Features/Content/DocumentSchema.cs` and `Seed/seed-content.json`: `project:blindspot`.
- Downloads: `/srv/downloads/blindspot/` mounted read-only. Packs are served public with range support.
- **Pack status:** `Features/Admin/ProjectsOverview.cs` reads the packs' `manifest.json` files and reports, per region, the build date, size, camera count and last camera refresh. It works like INIS's server health card and fails soft.

**Admin (`apps/web/src/features/admin/`):**

- Blindspot in Projects (`projects.tsx`): the document, releases, testers, and the pack-status table.
- A dashboard card; `content-edit.tsx`; a home tile in `components/project-tiles.tsx`; `site.projects[]`.

**Compose (`deploy/compose.yml`):**

- No new web container; the projects surface serves the site.
- One new light job service, **`blindspot-cameras`**: an hourly camera refresh that writes into the packs folder, hardened per the skill (read-only rootfs, `cap_drop ALL`, non-root, memory limit). It is followed by the updater.
- The monthly full build stays off the Web host (§6).

**Deploy:**

- NPM proxy host `blindspot.aricummings.com` → `10.83.6.10:8183` with a Let's Encrypt certificate.
- A DNS record like the other subdomains.
- `deploy/README.md` host table; ledger entry.

**Tests:** Playwright on phone and desktop (the CrossNav link, pages, tester flow, downloads); xUnit for testers, releases and pack status.

## 13. Milestones (each ends green in CI with an installable build)

**M0 Brand and repo:**

- Accent in `packages/brand` and MASTER.md.
- Mark and all exports in nullsector-brand.
- Repo, AGPL, CI: build, tests, lint, the colour guard, and the **no-GMS guard** (fails if any `com.google.android.gms` or `com.google.android.play` class is in either flavour's dex).

**M1 Pipeline:**

- Measure the US Valhalla build cost.
- Oregon pack end to end, signed manifest, hosting.
- Committed McMinnville fixture pack.
- Camera job.

**M2 Map and regions:**

- Offline map with the three styles.
- Regions screen with resumable, verified downloads.
- Bottom sheet.

**M3 Cameras:**

- Parser and merge.
- Layer, clusters, cones, detail sheet, filters, counts, import, mark.
- Delta refresh.

**M4 Routing:**

- engine-valhalla and AvoidancePlanner.
- Fixture tests proving:
  - zero avoidable crossings;
  - the nudge fallback;
  - the budget relaxation order;
  - unavoidable endpoints;
  - multi-stop;
  - cross-pack routes.
- Plan screen and custom-route editing.

**M5 Search and sharing:**

- FTS5, ZIP, coordinates, reverse geocode.
- Saved places and recents.
- GPX export/import, links, QR, shortcuts, QS tile.

**M6 Navigate:**

- Ferrostar with reroute.
- TTS, speed limits, alerts, free drive.
- Foreground service, lock screen, BT auto-start.
- Trips & exposure.
- GPX-driven simulated drives in tests.

**M7 Car-display contract:** the module, the three transports, the debug viewer, and the spec handed over.

**M8 Polish and contribute:**

- Every §9 state and the motion spec.
- Accessibility pass.
- Learn screen, Spanish.
- OSM editing, watched areas.
- Screenshot tests at phone and tablet size.

**M9 Release:**

- Release workflow (`vX.Y.Z` → APK, AAB, SHA256SUMS, mapping).
- Play `alpha` closed test via the API (Lapboard's `play` job).
- Listing and data-safety ("no data collected").
- Own Google Group.
- 12 testers × 14 days in the shared tester system.
- **Parity checklist §10 fully ticked.**

**M10 Site:** everything in §12.

**M11 Retire OsmAnd-DeFlock:** a README pointer and archive, after Ari confirms.

## 14. Coordination

- **Ghost Kit thread** (via Aetheris, schema already sent): publish the feed in the §5 schema, or give us its format for an adapter, plus its location and update cadence. Radio detection stays in Ghost Kit.
- **Car-display agent:** gets `docs/spec/car-display.md` at M7.
- **aricummings.com:** §12 follows the INIS pattern. Brand changes land in `packages/brand` and nullsector-brand before any app work that uses them.

## 15. Questions and answers

1. **Name:** Blindspot (Ari). **Accent:** signal green, chosen by the planner as Ari asked (§8).
2. **Car display:** defaults to a tablet or head unit over Wi-Fi; **Ari confirms**. If Ari says otherwise, only the transport priority in §11 changes.
3. **Hosting and regions:** static packs on Ari's server, Oregon first, then one state at a time (Aetheris).
4. **Open: live traffic** (FlockHopper Pro uses TomTom). There is no free, private, keyless source. The default is to ship no traffic; Ari can approve an opt-in provider later.
5. **Open: tips or support link** on the site. The default is none.

## 16. Acceptance checks

1. On a LineageOS + microG Pixel **and** on a GMS-free emulator, in airplane mode with Oregon installed:
   - search (address, ZIP, coordinates);
   - plan three options with exposure ratings;
   - edit a custom route;
   - navigate with voice, speed limits and camera alerts, including on the lock screen;
   - reroute after a missed turn;
   - free drive with alerts.
2. The no-GMS guard passes for both flavours. A one-hour network capture shows traffic only to the pack server (plus OSM while editing), and none while navigating.
3. On the fixture pack:
   - Fewest cameras crosses no avoidable zone;
   - the nudge fallback and budget relaxation behave as in §4;
   - unavoidable cameras are listed by street;
   - plans take ≤ 3 s for 60 km and ≤ 10 s for 500 km on a Pixel 7-class phone.
4. Every row in §10 is ticked with a linked test or screenshot. The "Not copied" rows (#59–61) and the open traffic row (#6) match Ari's answers.
5. Camera merge follows §5. A Ghost Kit fixture shows up with its source. A user-marked camera can be submitted to the OSM dev API from a queued offline edit.
6. Downloads resume after the app is killed. A tampered file or manifest is rejected. Mixed build ids are warned about.
7. The debug viewer shows live `NavState` and can mute and cancel. The bound service refuses an app signed with a different key.
8. Every §9 state has a screenshot test. TalkBack completes plan → navigate. 200% font scale doesn't clip. Contrast checks pass. The CI colour guard passes.
9. The Play closed test is live on alpha with its own Google Group. The GitHub APK and the Play build update each other.
10. `blindspot.aricummings.com` is live in the house style with the green accent:
    - CrossNav and home tile;
    - tester form, downloads, learn, camera and state pages;
    - an admin Projects page with releases, testers and pack status;
    - the `blindspot-cameras` job running in the one compose;
    - Playwright green.

    The accent is in `tokens.css` with measured ratios, and the mark is in nullsector-brand.

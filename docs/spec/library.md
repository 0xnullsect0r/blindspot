# Blindspot's engine as a library

Blindspot's routing, packs, cameras and search are shared with Lapboard
(`~/Projects/lapboard`, `dev.nullsect0r.lapboard`). Both are AGPL-3.0 with the same copyright holder.
Lapboard builds these modules **from source**: it pins this repository as a git submodule at a
release tag and includes `apps/android` as a Gradle composite build. Nothing is published to a
Maven repository.

## Modules and coordinates

Group `dev.nullsect0r.blindspot`, version = the Blindspot release (`BLINDSPOT_VERSION`, e.g. `0.1.17`).
A consumer depends on `dev.nullsect0r.blindspot:<module>` and Gradle substitutes the included project.

| Module | Kind | What it is |
|---|---|---|
| `core` | Kotlin/JVM | Geometry, the camera model and index, `AvoidancePlanner` (Fastest / Fewest / Balanced), scoring, `Navigator` (follows a route, voice prompts, cameras ahead, off-route), `Alerter`, camera feeds and deltas, Valhalla request/response JSON (OSRM-shaped steps), search parsing, GPX. |
| `engine-valhalla` | Android library | valhalla-mobile (MIT) in-process behind core's `RoutingEngine`. |
| `navkit` | Android library | The Android side of the engine, no screens: `PackStore` + `PackWorker` + `DeltaWorker` (download, verify, unpack, camera refresh; docs/spec/packs.md), `RoutingService` (on-device Valhalla + planner), `CameraRepo` (packs + deltas + feeds + the user's marks), `SearchRepo` (offline FTS5 search, ZIPs, reverse geocode), `Http`, `LocationSource`, `Voice`. Assets: `regions.json`, `pack-key.pub`. |
| `carkit` | Android library | Android Auto pieces: `CarMapSurface` + `CarInput` (a composable on the car's map surface with the car's gestures), `CarManeuvers`, `LaneImage`, `CarNavInfo` (RoutingInfo / Trip for `NavigationManager`), `CarIntents` (navigate intents), `maneuverIcon`, `GestureReplay` (debug). |
| `car-contract` | Kotlin/JVM | The car-display contract (docs/spec/car-display.md); not used by Lapboard. |

Blindspot's `:app` depends on `navkit` and `carkit` and keeps everything that is Blindspot's own:
screens, settings, the database, `NavService` (the guidance service and its notification), trip
log, watched areas, OSM editing, its car screens (`CarScreens`, `CarHud`, `CarMap`).

## Using navkit

The app's `Application` implements `NavkitHost` (the pack and camera-refresh workers find it through
`applicationContext`):

```kotlin
interface NavkitHost {
    val navkitPacks: PackStore
    val navkitHttp: Http
    val navkitPackServer: String          // docs/spec/packs.md base URL
    val navkitNotificationIcon: Int       // download notification
    fun onPacksChanged()                  // routing.invalidate(); search.close(); cameras.reload()
    suspend fun onCameraDeltasFetched(changed: Boolean)
}
```

and builds the objects itself: `PackStore(ctx)`, `Http(userAgent)` (each app sends its own
User-Agent so the pack server can tell them apart: `Blindspot-Android/<v>`, `Lapboard/<v>`),
`RoutingService(ctx, packs)`, `SearchRepo(packs)`, `CameraRepo(ctx, packs, userCameras, scope, extraCameras = { emptyList() })` (`extraCameras`: feed cameras the app gets elsewhere, merged like the feed files; Blindspot passes Ghost Kit's fixed pins).
`PackWorker.start(ctx, region)` downloads a region; WorkManager's `SystemForegroundService` must be
declared with `foregroundServiceType="dataSync"` in the app's manifest.

Guidance: `Navigator(option.route, option.hits)` from core, fed with fixes. Each app runs its own
session loop (Blindspot in `NavService`; Lapboard ties it to a recording).

## Stability

- Stable: everything named above, the `NavkitHost` interface, pack contract 1, car contract 1.
- Everything else (internal helpers, Blindspot's `:app`) can change at any time.
- **A breaking change to a stable API bumps the minor version** (0.1.x → 0.2.0) and is noted in the
  release's changelog under "Library". Additions are not breaking.
- Fixes needed by Lapboard are made here first, released, then Lapboard bumps its pin.

## CI

`ci.yml` builds `navkit` and `carkit` and runs their unit tests with the app's.

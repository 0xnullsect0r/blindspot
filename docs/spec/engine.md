# blindspot-engine

The camera engine, shared with Ghost Kit (github.com/0xnullsect0r/ghost-kit, its PLAN §4).

## What it is

`apps/android/engine/` is a standalone Gradle build (pure Kotlin/JVM, no Android) named `blindspot-engine`,
coordinates `dev.nullsect0r:blindspot-engine`. It holds, in the same packages they always had:

| Package | Contents |
|---|---|
| `core.model` | `Camera`, `CameraSource`, `ZoneSettings` |
| `core.feed` | `CameraFeed` (the camera-feed GeoJSON of [camera-feed.md](camera-feed.md): parse, write, delta), `Merge` (the merge rule) |
| `core.geo` | `Geo`, `LatLon`, `BBox`, `Polyline`, `LocalFrame`/`Planar`, `RTree`, `CameraIndex`, `Zones` |
| `core.avoid` | `Scoring` and `Exposure` (proximity penalty, exposure bands) |

Everything else (the avoidance planner, routing, navigation, GPX, links, updates, Valhalla JSON) stays in `:core`,
which depends on the engine with `api("dev.nullsect0r:blindspot-engine")`.

## How it is consumed

- **Blindspot**: `settings.gradle.kts` has `includeBuild("engine")`; Gradle substitutes the coordinates with the
  included build. Its tests run with `./gradlew :engine:test` (in CI).
- **Ghost Kit**: this repository is a git submodule at `apps/android/engine` in Ghost Kit, pinned to an
  `engine-vX.Y.Z` tag, and Ghost Kit's settings include `engine/apps/android/engine`. F-Droid builds submodules, so
  both apps stay reproducible.

## Rules

- A change to the engine is made here first, passes Blindspot's CI, and gets a new `engine-vX.Y.Z` tag. Ghost Kit
  then moves its submodule to that tag.
- No Android, no I/O, no network in the engine. Only kotlinx.serialization.
- The feed schema stays backward-compatible: unknown properties are ignored (Ghost Kit's sighting fields rely on
  this; see camera-feed.md).

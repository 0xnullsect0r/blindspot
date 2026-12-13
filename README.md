# Blindspot

Drive around the cameras. An offline, open-source, free Android route planner that plans driving
routes around automated licence-plate readers (Flock and other ALPRs).

- **Offline:** routing (Valhalla on the phone), the map, search and turn-by-turn navigation run on
  the device after you download your state.
- **Private:** your location never leaves the phone. No accounts, analytics, ads or API keys. No
  Google Play Services.
- **Free:** everything, AGPL-3.0.

Site: <https://blindspot.aricummings.com> · Plan: [`PLAN.md`](PLAN.md) · Specs: [`docs/spec/`](docs/spec)

## Layout

| Path | What |
|---|---|
| `apps/android/` | The app (Kotlin, Compose; modules `app`, `core`, `engine-valhalla`, ...) |
| `pipeline/` | Region pack builder (Valhalla tiles, PMTiles basemap, search index, cameras) and the hourly camera job |
| `docs/spec/` | Contracts: camera feed, packs, avoidance, UI, car display, ... |
| `store/` | Play listing |

## Build

```sh
cd apps/android && ./gradlew assembleGithubDebug test
```

## Data

Camera data © OpenStreetMap contributors (ODbL), via DeFlock. Map data © OpenStreetMap
contributors, Protomaps basemap. Routing by Valhalla. Navigation by Ferrostar. Map by MapLibre.

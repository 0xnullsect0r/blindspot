# Blindspot pipeline

Builds the region packs the app downloads (`docs/spec/packs.md`) and keeps their cameras fresh
(`docs/spec/camera-feed.md`). Two images:

| Image | Dockerfile | What |
|---|---|---|
| `blindspot-builder` | `Dockerfile` | Monthly pack build on the build host (AriPC). `ghcr.io/valhalla/valhalla:3.9.2` + osmium-tool, pyosmium 4, pmtiles 1.31. Entry point `python3 -m blindspot_pipeline` |
| `blindspot-cameras` | `cameras_job/Dockerfile` | Hourly camera refresh on the web host. `python:3.12-alpine`, stdlib only, uid 10001, read-only rootfs |

Valhalla is pinned to **3.9.2** because that is what Rallista valhalla-mobile 0.6.6 bundles
(its `src/valhalla` submodule is the 3.9.2 release commit `a919bb6`). Tiles from a newer Valhalla
may not load on the phone; bump both together.

## Layout

```
blindspot_pipeline/   cameras.py (stdlib: tag mapping, directions, merge, delta), search.py,
                      zipdb.py, manifest.py, signing.py, regions.py, cli.py (entry point)
cameras_job/          job.py + Dockerfile for the hourly service
keys/pack-key.pub     Ed25519 public key (raw 32 bytes, base64); the app pins this
fixtures/mcminnville/ signed McMinnville, Oregon test pack (~15 km box) for app tests/emulators
tests/                pytest
build.sh              host wrapper: images, US build, region build, publish
```

Work happens under `$BUILD_ROOT` (default `~/blindspot-build`, never in the repo):
`src/` downloads, `work/` intermediates, `out/packs/` the tree that is published.

## Signing key

- Private: `~/.config/blindspot/pack-signing.key` (PKCS#8 PEM, mode 600). Generated once with
  `python -m blindspot_pipeline keygen`; `keygen` refuses to overwrite. **Never commit it**
  (`*.key` is git-ignored). Back it up offline: losing it means shipping an app update with a
  new pinned key.
- Public: `keys/pack-key.pub`, copied into the app as `apps/android/navkit/src/main/assets/pack-key.pub`.
- `manifest.json.sig` is the base64 Ed25519 signature of `manifest.json`'s exact bytes.
  `build.sh verify <pack dir>` checks signature, sizes and hashes the way the app does.

## Build a region

```sh
pipeline/build.sh image                 # once, and after code changes
pipeline/build.sh test                  # pytest inside the builder image
pipeline/build.sh zip                   # us/zip.sqlite (Census ZCTA gazetteer), shared by all packs
pipeline/build.sh us-pbf                # US OSM data -> src/us/us.osm.pbf
pipeline/build.sh admins                # Valhalla admin DB from the US PBF (countries + states)
pipeline/build.sh us-tiles 2027-01-01   # US-wide Valhalla tileset -> work/us-2027-01-01
pipeline/build.sh region oregon --tileset /build/work/us-latest --build-id 2027-01-01
pipeline/build.sh publish oregon --zip  # rsync to the web host, rotate previous, write index.json
```

`region <slug>` steps (each logged with timings in `work/<slug>/build-<id>.json`):

1. Bbox from Geofabrik's `<slug>.poly`; the state PBF from Geofabrik (`--pbf` to use a local file).
2. Valhalla: `valhalla_build_extract -b <bbox + 10 km>` cuts every level 0/1/2 tile touching the
   box from the US tileset (`--tileset`) into an uncompressed `valhalla.tar` with `index.bin`.
   Without `--tileset` it builds a standalone tileset from the state PBF (with
   `valhalla_build_admins` data from `--admin-db`, which `build.sh` passes automatically once
   `admins` has run, and `valhalla_build_timezones`), and `valhalla_build` becomes
   `<build>-<slug>` so the app never combines it with other packs.
3. `basemap.pmtiles`: `pmtiles extract` from the newest Protomaps daily planet
   (`https://build.protomaps.com/YYYYMMDD.pmtiles`), state bbox, `--maxzoom 15`.
4. `search.sqlite` (pyosmium, one pass): places, one row per street name per city, addresses,
   named POIs, FTS5 over name/city/street, and the `addr` reverse-geocode table.
5. `cameras.geojson.gz`: deflock-data's hourly US file (Overpass if that fails), normalised,
   merged with Ghost Kit's feed (`GHOSTKIT_FEED`, default `~/Projects/ghost-kit/feeds/…` if
   present), cut to bbox + 10 km.
6. `manifest.json` + `manifest.json.sig`, verified before the pack is moved into
   `out/packs/<slug>`; the build it replaces moves to `out/packs/<slug>/previous/`.

Useful flags: `--bbox w,s,e,n --name` for custom areas, `--clip` (clip the PBF to the box first),
`--maxzoom`, `--margin-km`, `--basemap-source`, `--cameras-from file.geojson` (offline/tests).

### US source data and admin boundaries

- `US_PBF_SOURCE=osmfr` (default) downloads openstreetmap.fr's four US regions in parallel and
  merges them (`osmium merge -H | osmium time-filter`, keeping the newest version of objects on
  region borders); `US_PBF_SOURCE=geofabrik` uses Geofabrik's `us-latest`. From AriPC, Geofabrik
  throttled to ~0.3 MB/s and then ~0.4 KB/s; osm.fr gave 4–8 MB/s in total. osm.fr's regions
  are refreshed on different days (2026-12-07 to 12-13 in the first build).
- **osm.fr's US regions cover the lower 48 + DC only. Alaska, Hawaii and Puerto Rico are not in
  them**; for those states use `US_PBF_SOURCE=geofabrik` (or merge Geofabrik's `alaska`,
  `hawaii`, `puerto-rico` extracts into `src/us/` before `us-pbf`).
- Valhalla's admin DB needs whole boundary polygons, which no state or regional extract has (the
  US country relation's offshore ways fall outside every cut). `build.sh admins` takes the
  boundary relations from the US PBF plus relation 148838 (United States) from the OSM API
  (`relation/148838/full`, ~30 MB) and builds `work/admins/admins.sqlite`: United States + 49
  states (all but Alaska and Hawaii, whose relations aren't in the osm.fr data). Every later
  Valhalla build (US, standalone, fixture) reuses it, so edges carry `US` / `OR`.
- AriPC's IP is banned from overpass-api.de, and other public Overpass mirrors were failing on
  2026-12-13, so nothing in the monthly build depends on Overpass. The camera fallback still
  tries three mirrors (the web host has a different IP).

### US build cost (measured 2026-12-13 on AriPC)

| | |
|---|---|
| Input | `us.osm.pbf` 13.5 GB (lower 48 + DC), merged in 3 min 40 s |
| Admin DB | 75 s |
| `valhalla_build_tiles` | **1 h 07 min** wall (parse 21 min, graph build/enhance ~30 min, hierarchy/shortcuts/restrictions ~15 min) with 16 threads, 256 MB tile cache per thread, `nice`/`ionice`, while the desktop ran Unreal Editor and two emulators |
| Memory | container peak **16.6 GiB** (sampled each minute); the 28 GiB cap was never hit. Valhalla also leans on the page cache for its memory-mapped temp files, so `getrusage` peak RSS (288 GB) is meaningless |
| Disk | work dir peak **83 GB** (temporary `*.bin` files); final tile dir **21.1 GB**, 15,089 tiles |
| Per-state cut | `valhalla_build_extract -b`: 2 s for Oregon (679 tiles, 560 MB tar incl. the +10 km margin) |

An idle AriPC can use `US_THREADS=32 US_CACHE_MB=1024 US_MEM=56g` for a faster build. Plan for
~100 GB free under `$BUILD_ROOT/work` per build, plus ~20 GB per kept tileset.

### Oregon, build 2026-12-13 (cut from the US tileset)

| File | Size |
|---|---|
| `valhalla.tar` | 560 MB (679 tiles, bbox + 10 km) |
| `basemap.pmtiles` | 509 MB (z0–15) |
| `search.sqlite` | 270 MB (917k addresses, 112k streets, 79k POIs, 1.6M reverse-geocode points) |
| `cameras.geojson.gz` | 18 KB (832 cameras) |
| total | ~1.34 GB; the whole `region` step takes ~1.5 min once the US tileset exists |

### Add a state

1. Its slug is the Geofabrik name (`regions.py` lists them all): `build.sh region washington
   --tileset /build/work/us-latest --build-id <same id as the others>`.
2. `build.sh verify ~/blindspot-build/out/packs/washington`, then `build.sh publish washington`.
3. Check the web host's disk first (`df -h /srv`): a state is ~0.3–3 GB, ×2 with the previous
   build. All 50 states are ~17 GB per build.
4. The camera job picks the new region up on its next run (it scans for `*/manifest.json`).

### Fixture

`build.sh fixture` rebuilds `fixtures/mcminnville/` (box `-123.30,45.14,-123.11,45.28`, a clip of
the Oregon PBF with its own small Valhalla build, basemap z15) and copies it into the repo. It
must stay small (< 30 MB, no LFS); `tests/test_fixture.py` verifies its signature and contents.
Commit the result after a rebuild.

## Schedule and retention

- **Monthly** (first weekend): `us-pbf` (delete `src/us/*.pbf` first so it re-downloads),
  `admins`, `us-tiles <date>`, `region <slug> --tileset … --build-id <date>` for every published
  state, `zip`, `publish <slugs…> --zip`. Every published pack must share the build id so
  cross-state routes work.
- **Retention**: latest + one previous. `publish` moves the live files into
  `<region>/previous/` (deleting the older one) and puts the new files in place, manifest and
  signature last. Rollback: move `previous/*` back. Locally, delete `work/us-<old id>` once the
  new build is published (a US tileset is tens of GB).
- **Hourly**: the camera job (below).

## Publishing

`build.sh publish` uses `WEB_HOST` (default `root@10.83.6.10`, the web host; `ssh web` is not
an alias on AriPC) and `WEB_DEST` (default `/srv/downloads/blindspot/packs`). It uploads with
`rsync --partial` into `.incoming/<slug>/`, swaps on the server, rewrites `index.json` from the
local `out/packs/*/manifest.json`, and chowns each `<region>/` dir to uid 10001 so the camera job can write
its two files. Public URL: `https://blindspot.aricummings.com/downloads/blindspot/packs/`.

## Hourly camera job: `blindspot-cameras`

For each `<region>/manifest.json` under `/data` it fetches fresh cameras (deflock-data
`cameras-us-hourly.geojson.gz` once per run; Overpass per region only if that fails), merges
Ghost Kit's feed, diffs against the pack's `cameras.geojson.gz` and atomically writes
`<region>/cameras-<region>.delta.json.gz` and `<region>/status.json`. It never touches signed
files or `index.json`. A refresh that would drop below half the pack's cameras is refused (old
delta kept). One failing region does not block the others; exit status 1 if any failed.

Compose service (for `~/aricummings.com/deploy/compose.yml`):

```yaml
  blindspot-cameras:
    image: blindspot-cameras:latest        # docker build -f pipeline/cameras_job/Dockerfile -t blindspot-cameras pipeline
    command: ["--loop"]                    # run at start, then hourly at :20 UTC-aligned
    restart: unless-stopped
    user: "10001:10001"
    read_only: true
    cap_drop: [ALL]
    security_opt: ["no-new-privileges:true"]
    mem_limit: 512m
    cpus: 0.5
    tmpfs: ["/tmp:size=16m"]
    environment:
      PACKS_DIR: /data
      GHOSTKIT_FEED: ""                    # optional: URL or path of ghostkit-cameras.geojson
      GHOSTKIT_TOKEN: ""                   # optional: GitLab token if GHOSTKIT_FEED is a private raw URL
      # INTERVAL_SECONDS: "3600"  RUN_AT_MINUTE: "20"  MIN_RATIO: "0.5"  DEFLOCK_URLS: "…"
    volumes:
      - /srv/downloads/blindspot/packs:/data   # read-write; owned by 10001
```

- Schedule: hourly. With `--loop` the container runs once at start, then at minute
  `RUN_AT_MINUTE` (default 20, after deflock-data's :05 fetch lands) of every hour. Without
  `--loop` it runs once and exits, for a cron/ofelia-style scheduler (`0 * * * *`, ~:20).
- Network: outbound HTTPS to `data.dontgetflocked.com` (and the Overpass mirrors as fallback,
  and the Ghost Kit URL if set). No inbound ports.
- Resources: one run downloads ~31 MB and peaks around 300 MB RSS; it takes ~10–20 s.
- Ghost Kit's feed is public (the research repo `github.com/0xnullsect0r/ghost-kit-research`; the
  name `ghost-kit` on GitHub belongs to the Ghost Kit app, not this feed):
  `GHOSTKIT_FEED=https://raw.githubusercontent.com/0xnullsect0r/ghost-kit-research/main/feeds/ghostkit-cameras.geojson`,
  no token (production sets it through `BLINDSPOT_GHOSTKIT_FEED` since 2026-12-17). A local path
  works too. Unset or unreachable, the job runs on OSM cameras alone. The feed is empty today.
  `GHOSTKIT_TOKEN` is only for a private GitLab copy (sent as `PRIVATE-TOKEN`); leave it unset for
  the public URL.
- Logs: one line per region (`oregon: {'cameras': 812, 'added': 3, 'removed': 1}`).

## Tests

`pytest pipeline/tests` (or `build.sh test`): direction parsing, OSM/deflock normalisation, the
merge rule, deltas, the job (writes only delta + status), manifest signing/verification,
index.json, search.sqlite contents from a tiny hand-made OSM file (FTS, reverse-geocode cell
query uses the index), zip.sqlite parsing, and the committed fixture's signature.

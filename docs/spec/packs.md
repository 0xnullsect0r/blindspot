# Region packs, contract 1

A region is a US state (Geofabrik boundary), slug = Geofabrik name (`oregon`, `new-york`).
Packs are static files under one base URL, default
`https://blindspot.aricummings.com/downloads/blindspot/packs/` (changeable in Settings → Advanced).

## Layout

```
index.json                              every published region (below)
<region>/manifest.json                  build id, files, sizes, sha256; signed
<region>/manifest.json.sig              Ed25519 signature of manifest.json's exact bytes (base64)
<region>/valhalla.tar                   Valhalla tiles (tile dir layout inside the tar)
<region>/basemap.pmtiles                Protomaps basemap extract (bbox), maxzoom 15
<region>/search.sqlite                  search index (below)
<region>/cameras.geojson.gz             docs/spec/camera-feed.md
<region>/cameras-<region>.delta.json.gz hourly delta against this build
<region>/status.json                    hourly: camera count and last refresh (unsigned)
us/zip.sqlite                           ZCTA centroids, shared by every pack
```

## index.json

```json
{ "schema": "blindspot-index/1", "build": "2026-12-01", "generated": "...",
  "regions": [ { "id": "oregon", "name": "Oregon", "bbox": [w,s,e,n], "size": 312000000,
                 "cameras": 812, "build": "2026-12-01" } ] }
```

## manifest.json

```json
{ "schema": "blindspot-pack/1", "region": "oregon", "name": "Oregon",
  "build": "2026-12-01", "osm_timestamp": "2026-11-30T21:00:00Z", "bbox": [w,s,e,n],
  "valhalla_build": "2026-12-01", "cameras": 812,
  "files": { "valhalla.tar": {"size": 1, "sha256": "…"}, "basemap.pmtiles": {…},
             "search.sqlite": {…}, "cameras.geojson.gz": {…} } }
```

The app pins the Ed25519 public key (`navkit/src/main/assets/pack-key.pub`), rejects a manifest
whose signature fails, and rejects any file whose size or sha256 differs. Deltas are not in the
manifest (they change hourly); they are small, schema-checked, and only ever add or remove
cameras. Packs with the same `valhalla_build` can be combined for cross-state routes; the app
warns about mixed builds and offers Update all.

## search.sqlite

```sql
CREATE TABLE place(id INTEGER PRIMARY KEY, name TEXT, kind TEXT, lat REAL, lon REAL,
                   rank INTEGER, city TEXT, street TEXT, housenumber TEXT, postcode TEXT, cat TEXT);
-- kind: state | city | town | village | hamlet | suburb | street | address | poi
-- cat: a POI's main tag as key=value (amenity=fuel, shop=supermarket), else NULL; added 2026-12-31
CREATE INDEX place_cat ON place(cat) WHERE cat IS NOT NULL;
CREATE VIRTUAL TABLE place_fts USING fts5(name, city, street, content='place', content_rowid='id',
                                          tokenize='unicode61 remove_diacritics 2');
CREATE TABLE addr(lat REAL, lon REAL, label TEXT);   -- reverse geocode, with an index on a grid cell
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
```

- `rank`: higher is more important. state 100, city 80, town 60, village 40, suburb 30, hamlet 20
  (places add up to 19 for population), street 15, poi 10, address 5.
- `name`: for `address` rows it is `<housenumber> <street>`; `street` and `housenumber` are also set.
  Streets are one row per name per city. `city` is `addr:city` or the nearest settlement.
- `addr` holds addresses (`611 NE Third Street, McMinnville`) and points every 250 m along named
  streets (`NE Third Street, McMinnville`). The grid cell is 0.01°, indexed by expression:
  `CREATE INDEX addr_cell ON addr(CAST(lat * 100 AS INTEGER), CAST(lon * 100 AS INTEGER))`.
  Query the 3×3 cells around a point with the same expressions so SQLite uses the index:
  `WHERE CAST(lat * 100 AS INTEGER) BETWEEN :cy - 1 AND :cy + 1 AND CAST(lon * 100 AS INTEGER)
  BETWEEN :cx - 1 AND :cx + 1` with `cy = (int)(lat * 100)`, `cx = (int)(lon * 100)` (truncation
  toward zero, as SQLite's CAST does), then order by distance.
- `cat`: the first of `amenity`, `shop`, `tourism`, `leisure`, `craft`, `healthcare`. The app's category
  searches ("food", "gas", "coffee near me") match it where present; packs built before it have no
  `cat` column and are searched by the words and brands in POI names instead (`PoiCategory`).
- `meta`: `schema` (`blindspot-search/1`), `region`, `build`, `osm_timestamp`, `addr_cell_deg`,
  `count_<kind>`.

## us/zip.sqlite

`CREATE TABLE zip(zip TEXT PRIMARY KEY, lat REAL, lon REAL, state TEXT)`: Census ZCTA
gazetteer centroids (public domain). `state` is the USPS code (`OR`) of the state holding most of
the ZCTA's land (Census 2020 ZCTA-to-county relationship file).

## valhalla.tar

Built with Valhalla **3.9.2**, the version Rallista valhalla-mobile 0.6.6 bundles, with admin and
timezone data. The tar is written by `valhalla_build_extract`: an uncompressed tar with
`index.bin` first and the tiles in tile-dir layout (`0/…`, `1/…`, `2/…/….gph`), so it can be used
in place as `mjolnir.tile_extract` (memory-mapped) or unpacked as `mjolnir.tile_dir`.
`valhalla_build` is the US build id (a date) when the pack was cut from the US-wide build. A
pack built from its own state data instead has `valhalla_build` = `<build>-<region>`
(`2026-12-13-oregon`), which never equals another pack's, so the app treats it as uncombinable. Such
standalone packs (Alaska, Hawaii and Puerto Rico, which the US-wide build doesn't cover) are left out of
the mixed-builds warning: they share no roads with other packs, and Update all couldn't make them match.

## Builds

One US-wide Valhalla build per month (tile ids are only consistent within a build); each state's
`valhalla.tar` is the set of level 0/1/2 tiles intersecting the state's bbox + 10 km. The
hourly camera job only writes `<region>/cameras-<region>.delta.json.gz` and `<region>/status.json`
(`{"cameras": n, "cameras_updated": "...", "build": "..."}`); it never touches signed files.
Cameras in a pack (and its deltas) are those inside the state bbox + 10 km, like the tiles.
Retention: the latest build plus one previous. The previous build is kept under
`<region>/previous/` with the same layout (manifest, signature and files) for rollback; the app
never reads it.

## Other apps

Lapboard (`dev.nullsect0r.lapboard`) uses the same packs through `navkit` (docs/spec/library.md),
from the same server and with the same signature check. It identifies itself as
`User-Agent: Lapboard/<version>` (Blindspot sends `Blindspot-Android/<version>`), so the two apps'
traffic can be told apart in the server logs. Neither app sends anything about the user or location.

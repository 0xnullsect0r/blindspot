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

The app pins the Ed25519 public key (`app/src/main/assets/pack-key.pub`), rejects a manifest
whose signature fails, and rejects any file whose size or sha256 differs. Deltas are not in the
manifest (they change hourly); they are small, schema-checked, and only ever add or remove
cameras. Packs with the same `valhalla_build` can be combined for cross-state routes; the app
warns about mixed builds and offers Update all.

## search.sqlite

```sql
CREATE TABLE place(id INTEGER PRIMARY KEY, name TEXT, kind TEXT, lat REAL, lon REAL,
                   rank INTEGER, city TEXT, street TEXT, housenumber TEXT, postcode TEXT);
-- kind: state | city | town | village | hamlet | suburb | street | address | poi
CREATE VIRTUAL TABLE place_fts USING fts5(name, city, street, content='place', content_rowid='id',
                                          tokenize='unicode61 remove_diacritics 2');
CREATE TABLE addr(lat REAL, lon REAL, label TEXT);   -- reverse geocode, with an index on a grid cell
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
```

## us/zip.sqlite

`CREATE TABLE zip(zip TEXT PRIMARY KEY, lat REAL, lon REAL, state TEXT)`: Census ZCTA
gazetteer centroids (public domain).

## Builds

One US-wide Valhalla build per month (tile ids are only consistent within a build); each state's
`valhalla.tar` is the set of level 0/1/2 tiles intersecting the state's bbox + 10 km. The
hourly camera job only writes `<region>/cameras-<region>.delta.json.gz` and `<region>/status.json`
(`{"cameras": n, "cameras_updated": "...", "build": "..."}`); it never touches signed files.
Retention: the latest build plus one previous.

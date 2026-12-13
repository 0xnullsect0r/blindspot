# Camera feed (`cameras.geojson`), contract 1

The one camera format every Blindspot source produces and the app reads: the pack's
`cameras.geojson.gz`, the hourly delta, Ghost Kit's feed, and a user's exported marks.

## File

A GeoJSON `FeatureCollection` of `Point` features (WGS84, `[lon, lat]`). Top-level members:

| Member | Type | Meaning |
|---|---|---|
| `type` | `"FeatureCollection"` | |
| `schema` | `"blindspot-cameras/1"` | Optional in third-party feeds; the app assumes 1 when absent |
| `generated` | ISO 8601 | When the file was written |
| `region` | string | Region slug (`oregon`) for pack files; absent for feeds |
| `features` | array | Cameras |

## Feature properties

| Property | Type | Required | Meaning |
|---|---|---|---|
| `id` | string | yes | Source-prefixed and stable: `osm:node/123`, `osm:way/45`, `gk:<id>`, `user:<uuid>` |
| `directions` | number[] | no | Bearings in degrees (0 = north, clockwise) the camera faces. Empty or absent = unknown |
| `fov` | number | no | Field of view in degrees. Default 70 |
| `brand` | string | no | `Flock Safety`, `Motorola Solutions`, ... (OSM `brand`/`manufacturer`/`surveillance:brand`) |
| `operator` | string | no | Who runs it |
| `model` | string | no | |
| `zone` | string | no | OSM `surveillance:zone` (`traffic`, `parking`, ...) |
| `mount` | string | no | OSM `camera:mount` (`pole`, `wall`, ...) |
| `ref` | string | no | |
| `start_date` | string | no | |
| `source` | `"osm" \| "ghostkit" \| "user"` | yes | Unknown values are read as `ghostkit` if the id starts with `gk:`, else ignored |
| `confidence` | number 0–1 | no | Default 1.0 for `osm`, 0.8 for `ghostkit`, 1.0 for `user` |
| `last_seen` | ISO 8601 date | no | Last time someone confirmed it |
| `verified` | boolean | no | Confirmed in person |
| `merged_ids` | string[] | no | Set by the merge rule: every source id folded into this camera, `id` first (`["osm:node/1", "gk:7"]`) |

Unknown properties are kept and ignored. A feature with a missing or invalid point is skipped,
never fatal.

### OSM tag mapping (pipeline)

Nodes and ways with `man_made=surveillance` and `surveillance:type=ALPR` (ways become their
centroid). `direction` or `camera:direction` (`0;180`, `NE`, `45-135` → mid) → `directions`;
`brand` | `manufacturer` | `surveillance:brand` → `brand`; `operator` | `surveillance:operator`;
`model` | `surveillance:model`; `surveillance:zone`; `camera:mount`; `ref`; `start_date`.

## Delta

`cameras-<region>.delta.json.gz`, relative to the pack's build:

```json
{ "schema": "blindspot-cameras-delta/1", "region": "oregon", "base_build": "2026-12-01",
  "generated": "2026-12-12T22:00:00Z", "added": [<Feature>...], "removed": ["osm:node/1"] }
```

`added` also carries changed cameras (same id replaces). The app applies the newest delta on top
of the pack's file; it never applies a delta whose `base_build` differs from the pack's build id.

## Merge rule

Two cameras from different sources within **20 m** whose directions agree within **30°** (or
either has no direction) are one camera. OSM wins on position and fields; directions are the
union; `confidence` is the maximum; every source id is kept (`merged_ids`) and shown in the detail
sheet. The winner keeps its fields and only fills fields it lacks from the other; `verified` is
true if either is, `last_seen` is the later one. Two cameras from the same source (two OSM
cameras, two Ghost Kit cameras) are never merged with each other; a camera absorbs at most one
camera per other source, the nearest.

## Sources

- **OSM/DeFlock**: the pipeline, hourly (deflock-data, Overpass as fallback). deflock-data's
  public hourly US file is `https://data.dontgetflocked.com/cameras-us-hourly.geojson.gz` (plain
  JSON despite the name; properties `osmId`, `osmType`, `direction`, `directions`, `brand`,
  `operator`, `surveillanceZone`, `mountType`, `ref`, `startDate`, `osmTimestamp`). It does not
  carry `model`; `last_seen` is the date of the OSM element's last edit.
- **Ghost Kit**: `feeds/ghostkit-cameras.geojson` in the Ghost Kit repo, already in this schema.
  Verified cameras not yet in OSM. The pipeline merges it; the app can also import any feed file.
- **User**: marks made on the phone; exported as a feed file with `source: "user"`.

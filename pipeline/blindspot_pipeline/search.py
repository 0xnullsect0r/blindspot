"""search.sqlite builder (docs/spec/packs.md 'search.sqlite').

One pass over the region PBF with pyosmium (node locations kept for way centroids):
places, named streets (one row per name per city), addresses and named POIs, plus the
reverse-geocode table `addr` (addresses and points sampled along named streets).
"""
from __future__ import annotations

import math
import os
import sqlite3

import osmium

from .cameras import haversine_m

SCHEMA = "blindspot-search/1"

DDL = """
CREATE TABLE place(id INTEGER PRIMARY KEY, name TEXT, kind TEXT, lat REAL, lon REAL,
                   rank INTEGER, city TEXT, street TEXT, housenumber TEXT, postcode TEXT, cat TEXT);
CREATE VIRTUAL TABLE place_fts USING fts5(name, city, street, content='place', content_rowid='id',
                                          tokenize='unicode61 remove_diacritics 2');
CREATE TABLE addr(lat REAL, lon REAL, label TEXT);
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
"""
# Grid cell = 0.01 degree; the app queries the 3x3 cells around a point with the same
# expressions so SQLite uses the index (documented in packs.md).
# POIs by category ("amenity=fuel"): the app's "gas", "food", "coffee" searches (packs.md).
CAT_INDEX = "CREATE INDEX place_cat ON place(cat) WHERE cat IS NOT NULL"
CAT_KEYS = ("amenity", "shop", "tourism", "leisure", "craft", "healthcare")
ADDR_INDEX = "CREATE INDEX addr_cell ON addr(CAST(lat * 100 AS INTEGER), CAST(lon * 100 AS INTEGER))"

PLACE_KINDS = {"state": "state", "city": "city", "town": "town", "village": "village",
               "hamlet": "hamlet", "suburb": "suburb", "neighbourhood": "suburb", "quarter": "suburb"}
# Higher rank = more important. Places get a population bonus (0-19).
BASE_RANK = {"state": 100, "city": 80, "town": 60, "village": 40, "suburb": 30, "hamlet": 20,
             "street": 15, "poi": 10, "address": 5}
# Radius (m) within which a place names the city of nearby objects that lack addr:city.
CITY_RADIUS = {"city": 15000, "town": 7000, "village": 3500, "hamlet": 1500}

STREET_HIGHWAYS = {
    "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
    "living_street", "service", "pedestrian", "road", "motorway_link", "trunk_link",
    "primary_link", "secondary_link", "tertiary_link", "track", "busway",
}
POI_KEYS = ("amenity", "shop", "tourism", "leisure", "office", "craft", "healthcare", "historic",
            "aeroway", "railway", "public_transport", "natural", "man_made", "sport", "club",
            "emergency", "building")
POI_SKIP = {("railway", "rail"), ("railway", "abandoned"), ("natural", "tree"), ("natural", "water"),
            ("natural", "wood"), ("man_made", "surveillance"), ("building", "yes"),
            ("building", "house"), ("building", "residential"), ("building", "garage"),
            ("building", "shed"), ("natural", "scrub"), ("natural", "wetland"),
            ("natural", "grassland")}
STREET_SAMPLE_M = 250.0


def _rank(kind, tags=None) -> int:
    r = BASE_RANK[kind]
    if tags is not None and kind in ("city", "town", "village", "hamlet", "suburb", "state"):
        try:
            pop = int(str(tags.get("population", "0")).replace(",", "").split(".")[0])
        except ValueError:
            pop = 0
        if pop > 0:
            r += min(19, int(math.log10(pop) * 3))
    return r


def _centroid(nodes):
    pts = []
    for n in nodes:
        loc = n.location
        if loc.valid():
            pts.append((loc.lon, loc.lat))
    if not pts:
        return None
    if len(pts) > 1 and pts[0] == pts[-1]:
        pts = pts[:-1]
    return (sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))


def _cat(tags):
    """The POI's main tag as `key=value` (`amenity=fuel`), or None."""
    for k in CAT_KEYS:
        v = tags.get(k)
        if v and v != "no":
            return f"{k}={v}"
    return None


def _is_poi(tags) -> bool:
    for k in POI_KEYS:
        v = tags.get(k)
        if v and (k, v) not in POI_SKIP and v != "no":
            if k == "building" and "name" not in tags:
                return False
            return True
    return False


class _Collector:
    def __init__(self):
        self.places = []      # (name, kind, lat, lon, rank)
        self.streets = []     # (name, lat, lon, samples, postcode)
        self.addresses = []   # (hn, street, city, postcode, lat, lon)
        self.pois = []        # (name, lat, lon, street, hn, city, postcode, cat)
        self.max_ts = None

    def _ts(self, o):
        try:
            ts = o.timestamp
        except Exception:  # noqa: BLE001
            return
        if ts and (self.max_ts is None or ts > self.max_ts):
            self.max_ts = ts

    def obj(self, o, lon, lat, tags, way_nodes=None):
        name = tags.get("name")
        place = tags.get("place")
        if place in PLACE_KINDS and name and o.is_node():
            kind = PLACE_KINDS[place]
            self.places.append((name, kind, lat, lon, _rank(kind, tags)))
            return
        hn = tags.get("addr:housenumber")
        street = tags.get("addr:street") or tags.get("addr:place")
        if hn and street and hn.strip() not in ("0", ""):
            self.addresses.append((hn, street, tags.get("addr:city"), tags.get("addr:postcode"), lat, lon))
        if name and _is_poi(tags):
            self.pois.append((name, lat, lon, tags.get("addr:street"), tags.get("addr:housenumber"),
                              tags.get("addr:city"), tags.get("addr:postcode"), _cat(tags)))

    def street(self, w, tags):
        name = tags.get("name")
        pts = [(n.location.lon, n.location.lat) for n in w.nodes if n.location.valid()]
        if not pts:
            return
        samples = [pts[0]]
        acc = 0.0
        for a, b in zip(pts, pts[1:]):
            acc += haversine_m(a[1], a[0], b[1], b[0])
            if acc >= STREET_SAMPLE_M:
                samples.append(b)
                acc = 0.0
        mid = pts[len(pts) // 2]
        self.streets.append((name, mid[1], mid[0], samples, tags.get("postal_code")))


class _CityIndex:
    """Nearest named settlement (city/town/village/hamlet) within its radius."""

    def __init__(self, places, cell=0.2):
        self.cell = cell
        self.grid = {}
        for name, kind, lat, lon, _ in places:
            if kind in CITY_RADIUS:
                self.grid.setdefault(self._k(lon, lat), []).append((name, kind, lat, lon))

    def _k(self, lon, lat):
        return (math.floor(lon / self.cell), math.floor(lat / self.cell))

    def lookup(self, lon, lat):
        kx, ky = self._k(lon, lat)
        best, best_score = None, None
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for name, kind, plat, plon in self.grid.get((kx + dx, ky + dy), ()):
                    d = haversine_m(lat, lon, plat, plon)
                    rad = CITY_RADIUS[kind]
                    if d <= rad:
                        score = d / rad
                        if best_score is None or score < best_score:
                            best, best_score = name, score
        return best


def collect(pbf_path: str) -> _Collector:
    c = _Collector()
    keys = ("place", "highway", "addr:housenumber", "name")
    fp = (osmium.FileProcessor(pbf_path)
          .with_locations()
          .with_filter(osmium.filter.KeyFilter(*keys)))
    for o in fp:
        c._ts(o)
        tags = dict(o.tags)
        if o.is_node():
            loc = o.location
            if not loc.valid():
                continue
            c.obj(o, loc.lon, loc.lat, tags)
        elif o.is_way():
            if tags.get("highway") in STREET_HIGHWAYS and tags.get("name"):
                c.street(o, tags)
                continue
            if tags.get("highway"):
                continue
            if not o.is_closed():
                continue
            cen = _centroid(o.nodes)
            if cen:
                c.obj(o, cen[0], cen[1], tags)
    return c


def build(pbf_path: str, out_path: str, region: str, build_id: str, osm_timestamp: str | None = None,
          bbox=None) -> dict:
    """Build search.sqlite. Returns {'osm_timestamp': ..., counts...}."""
    c = collect(pbf_path)
    if bbox:
        w, s, e, n = bbox

        def keep(lat, lon):
            return w <= lon <= e and s <= lat <= n
    else:
        def keep(lat, lon):
            return True
    cities = _CityIndex(c.places)
    if os.path.exists(out_path):
        os.remove(out_path)
    db = sqlite3.connect(out_path)
    db.executescript("PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA page_size=4096;")
    db.executescript(DDL)
    rows = []
    addr_rows = []
    for name, kind, lat, lon, rank in c.places:
        if keep(lat, lon):
            city = None if kind in ("city", "town", "village", "state") else cities.lookup(lon, lat)
            rows.append((name, kind, lat, lon, rank, city, None, None, None))
    # Streets: one row per (name, city), at the segment middle closest to the group's centre.
    groups = {}
    for name, lat, lon, samples, pc in c.streets:
        city = cities.lookup(lon, lat)
        key = (name, city) if city else (name, round(lat / 0.05), round(lon / 0.05))
        groups.setdefault(key, []).append((lat, lon, pc, city))
        label = f"{name}, {city}" if city else name
        for slon, slat in samples:
            if keep(slat, slon):
                addr_rows.append((slat, slon, label))
    for key, segs in groups.items():
        clat = sum(s[0] for s in segs) / len(segs)
        clon = sum(s[1] for s in segs) / len(segs)
        lat, lon, pc, city = min(segs, key=lambda s: (s[0] - clat) ** 2 + (s[1] - clon) ** 2)
        if keep(lat, lon):
            rows.append((key[0], "street", lat, lon, BASE_RANK["street"], city, key[0], None, pc))
    for hn, street, city, pc, lat, lon in c.addresses:
        if not keep(lat, lon):
            continue
        city = city or cities.lookup(lon, lat)
        rows.append((f"{hn} {street}", "address", lat, lon, BASE_RANK["address"], city, street, hn, pc))
        addr_rows.append((lat, lon, f"{hn} {street}, {city}" if city else f"{hn} {street}"))
    seen_poi = set()
    for name, lat, lon, street, hn, city, pc, cat in c.pois:
        k = (name, round(lat, 3), round(lon, 3))  # same name within ~100 m: one row
        if k in seen_poi:
            continue
        seen_poi.add(k)
        if keep(lat, lon):
            rows.append((name, "poi", lat, lon, BASE_RANK["poi"], city or cities.lookup(lon, lat),
                         street, hn, pc, cat))
    rows.sort(key=lambda r: (-r[4], r[0]))
    db.executemany("INSERT INTO place(name,kind,lat,lon,rank,city,street,housenumber,postcode,cat) "
                   "VALUES (?,?,?,?,?,?,?,?,?,?)",
                   [(r[0], r[1], round(r[2], 6), round(r[3], 6), r[4], r[5], r[6], r[7], r[8],
                     r[9] if len(r) > 9 else None) for r in rows])
    db.execute(CAT_INDEX)
    db.execute("INSERT INTO place_fts(place_fts) VALUES('rebuild')")
    addr_rows.sort(key=lambda r: (int(r[0] * 100), int(r[1] * 100)))
    db.executemany("INSERT INTO addr(lat,lon,label) VALUES (?,?,?)",
                   [(round(a, 6), round(b, 6), l) for a, b, l in addr_rows])
    db.execute(ADDR_INDEX)
    ts = osm_timestamp or (c.max_ts.strftime("%Y-%m-%dT%H:%M:%SZ") if c.max_ts else None)
    counts = {}
    for (k, n) in db.execute("SELECT kind, count(*) FROM place GROUP BY kind"):
        counts[k] = n
    meta = {"schema": SCHEMA, "region": region, "build": build_id, "osm_timestamp": ts or "",
            "addr_cell_deg": "0.01", **{f"count_{k}": str(v) for k, v in counts.items()}}
    db.executemany("INSERT INTO meta VALUES (?,?)", list(meta.items()))
    db.execute("INSERT INTO place_fts(place_fts) VALUES('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    return {"osm_timestamp": ts, "counts": counts, "addr": len(addr_rows)}

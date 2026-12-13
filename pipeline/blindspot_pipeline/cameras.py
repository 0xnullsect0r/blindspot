"""Camera feed: fetch, normalise, merge and diff (docs/spec/camera-feed.md).

Standard library only, so the hourly camera job image stays tiny.
"""
from __future__ import annotations

import gzip
import io
import json
import math
import os
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone

SCHEMA = "blindspot-cameras/1"
DELTA_SCHEMA = "blindspot-cameras-delta/1"

# Public, hourly, US-only output of github.com/flockhopper3/deflock-data (data/README.md).
# Despite the .gz name the object is usually plain JSON; both are accepted.
DEFLOCK_US_URL = "https://data.dontgetflocked.com/cameras-us-hourly.geojson.gz"
DEFLOCK_CA_URL = "https://data.dontgetflocked.com/cameras-ca-hourly.geojson.gz"

OVERPASS_ENDPOINTS = [
    "https://overpass.deflock.org/api/interpreter",
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
]
USER_AGENT = os.environ.get("BLINDSPOT_USER_AGENT", "blindspot-pipeline/1.0")

MERGE_DISTANCE_M = 20.0
MERGE_ANGLE_DEG = 30.0
SOURCE_PRIORITY = {"osm": 0, "ghostkit": 1, "user": 2}

# ---------------------------------------------------------------------------
# Direction parsing (`0;180`, `NE`, `45-135` -> mid, `NB`, `north`, ...).
# Matches deflock-data's data/cameras/lib.mjs so both sources agree.

CARDINALS = {
    "N": 0, "NNE": 22.5, "NE": 45, "ENE": 67.5, "E": 90, "ESE": 112.5, "SE": 135, "SSE": 157.5,
    "S": 180, "SSW": 202.5, "SW": 225, "WSW": 247.5, "W": 270, "WNW": 292.5, "NW": 315,
    "NNW": 337.5,
}
SPELLED = {
    "NORTH": 0, "NORTHEAST": 45, "EAST": 90, "SOUTHEAST": 135, "SOUTH": 180,
    "SOUTHWEST": 225, "WEST": 270, "NORTHWEST": 315,
}
BOUND = {"NB": 0, "EB": 90, "SB": 180, "WB": 270}


def _norm(deg: float) -> float:
    return deg % 360.0


def _simple(token: str):
    t = token.strip().upper()
    if not t:
        return None
    for table in (CARDINALS, SPELLED, BOUND):
        if t in table:
            return float(table[t])
    try:
        v = float(t)
    except ValueError:
        return None
    return v if math.isfinite(v) else None


def _range_mid(start: float, end: float) -> float:
    raw = end - start
    arc = raw % 360.0
    if arc == 0 and raw != 0:
        return _norm(start + 180)
    return _norm(start + arc / 2)


def _token(token: str):
    t = token.strip()
    if not t:
        return None
    v = _simple(t)
    if v is not None:
        return _norm(v)
    dash = t.find("-", 1)
    if dash > 0:
        a, b = _simple(t[:dash]), _simple(t[dash + 1:])
        if a is not None and b is not None:
            return _range_mid(a, b)
    return None


def _clean(deg: float):
    deg = round(deg, 1)
    if deg == 360.0:
        deg = 0.0
    return int(deg) if deg == int(deg) else deg


def parse_directions(value) -> list:
    """Parse an OSM direction tag into a list of bearings (degrees, 0-360)."""
    if value is None:
        return []
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        return [_clean(_norm(float(value)))] if math.isfinite(value) else []
    if isinstance(value, list):
        out = []
        for v in value:
            for d in parse_directions(v):
                if d not in out:
                    out.append(d)
        return out
    out = []
    for tok in str(value).replace(",", ";").split(";"):
        d = _token(tok)
        if d is not None:
            d = _clean(d)
            if d not in out:
                out.append(d)
    return out


def angle_diff(a: float, b: float) -> float:
    d = abs(a - b) % 360.0
    return min(d, 360.0 - d)


def haversine_m(lat1, lon1, lat2, lon2) -> float:
    r = 6371008.8
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


def buffer_bbox(bbox, km: float):
    w, s, e, n = bbox
    dlat = km / 111.32
    dlon = km / (111.32 * max(0.01, math.cos(math.radians((s + n) / 2))))
    return [max(-180.0, w - dlon), max(-90.0, s - dlat), min(180.0, e + dlon), min(90.0, n + dlat)]


def in_bbox(lon, lat, bbox) -> bool:
    w, s, e, n = bbox
    return w <= lon <= e and s <= lat <= n


# ---------------------------------------------------------------------------
# Normalisation



# Brand spellings in OSM that name the same maker, and values that name none ("Unknown", stray letters).
_BRANDS = {
    "flock": "Flock Safety", "flock safety": "Flock Safety", "flocksafety": "Flock Safety", "flock safety inc": "Flock Safety",
    "live view technologies": "LiveView Technologies", "liveview": "LiveView Technologies", "lvt": "LiveView Technologies",
    "neology": "Neology", "neology, inc.": "Neology", "neology inc": "Neology",
    "motorola": "Motorola Solutions", "vigilant": "Motorola Solutions", "vigilant solutions": "Motorola Solutions",
    "axis": "Axis Communications", "genetec inc": "Genetec", "kapsch trafficcom": "Kapsch",
}
_NO_BRAND = {"unknown", "unk", "n/a", "na", "none", "yes", "no", "?"}


def canonical_brand(v):
    """One name per maker: "Flock" and "flock safety" -> "Flock Safety"; None for values that name no maker."""
    if v is None:
        return None
    t = " ".join(str(v).split())
    k = t.lower().rstrip(".")
    if len(k) < 2 or k in _NO_BRAND:
        return None
    return _BRANDS.get(k, _BRANDS.get(k + ".", t))

def _feature(lon, lat, props) -> dict:
    return {"type": "Feature",
            "geometry": {"type": "Point", "coordinates": [round(lon, 7), round(lat, 7)]},
            "properties": props}


def _first(tags, *keys):
    for k in keys:
        v = tags.get(k)
        if v not in (None, ""):
            return str(v).strip()
    return None


def is_alpr(tags: dict) -> bool:
    return tags.get("man_made") == "surveillance" and tags.get("surveillance:type") == "ALPR"


def from_osm(osm_type: str, osm_id: int, tags: dict, lon: float, lat: float, timestamp=None):
    """Map one OSM element's tags to a camera Feature (spec 'OSM tag mapping')."""
    if lon is None or lat is None or not is_alpr(tags):
        return None
    props = {"id": f"osm:{osm_type}/{osm_id}", "source": "osm"}
    dirs = parse_directions(_first(tags, "direction", "camera:direction"))
    if dirs:
        props["directions"] = dirs
    for key, tag_keys in (
        ("brand", ("brand", "manufacturer", "surveillance:brand")),
        ("operator", ("operator", "surveillance:operator")),
        ("model", ("model", "surveillance:model")),
        ("zone", ("surveillance:zone",)),
        ("mount", ("camera:mount",)),
        ("ref", ("ref",)),
        ("start_date", ("start_date",)),
    ):
        v = _first(tags, *tag_keys)
        if key == "brand":
            v = canonical_brand(v)
        if v:
            props[key] = v
    if timestamp:
        props["last_seen"] = str(timestamp)[:10]
    return _feature(lon, lat, props)


def from_deflock(f: dict):
    """Map a deflock-data feature (osmId/osmType/direction/...) to our schema."""
    try:
        lon, lat = f["geometry"]["coordinates"][:2]
        lon, lat = float(lon), float(lat)
    except (KeyError, TypeError, ValueError, IndexError):
        return None
    if not (math.isfinite(lon) and math.isfinite(lat)):
        return None
    p = f.get("properties") or {}
    if p.get("osmId") is None or p.get("osmType") not in ("node", "way", "relation"):
        return None
    props = {"id": f"osm:{p['osmType']}/{int(p['osmId'])}", "source": "osm"}
    dirs = parse_directions(p.get("directions") if p.get("directions") else p.get("direction"))
    if dirs:
        props["directions"] = dirs
    for key, src in (("brand", "brand"), ("operator", "operator"), ("model", "model"),
                     ("zone", "surveillanceZone"), ("mount", "mountType"), ("ref", "ref"),
                     ("start_date", "startDate")):
        v = p.get(src)
        if key == "brand":
            v = canonical_brand(v)
        if v not in (None, ""):
            props[key] = str(v)
    if p.get("osmTimestamp"):
        props["last_seen"] = str(p["osmTimestamp"])[:10]
    return _feature(lon, lat, props)


def normalise_feed_feature(f: dict):
    """Validate a feature that claims to already be in our schema (Ghost Kit, user feeds)."""
    try:
        if f.get("geometry", {}).get("type") != "Point":
            return None
        lon, lat = (float(x) for x in f["geometry"]["coordinates"][:2])
    except (AttributeError, KeyError, TypeError, ValueError):
        return None
    if not (math.isfinite(lon) and math.isfinite(lat) and -180 <= lon <= 180 and -90 <= lat <= 90):
        return None
    p = dict(f.get("properties") or {})
    fid = p.get("id")
    if not isinstance(fid, str) or not fid:
        return None
    src = p.get("source")
    if src not in SOURCE_PRIORITY:
        if fid.startswith("gk:"):
            src = "ghostkit"
        else:
            return None
    p["source"] = src
    if "brand" in p:
        p["brand"] = canonical_brand(p["brand"])
        if not p["brand"]:
            del p["brand"]
    if "directions" in p:
        p["directions"] = parse_directions(p["directions"])
        if not p["directions"]:
            del p["directions"]
    return _feature(lon, lat, p)


# ---------------------------------------------------------------------------
# Fetching


def _http_get(url: str, headers=None, timeout=120, data=None) -> bytes:
    req = urllib.request.Request(url, data=data, headers={"User-Agent": USER_AGENT, **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def _maybe_gunzip(b: bytes) -> bytes:
    return gzip.decompress(b) if b[:2] == b"\x1f\x8b" else b


def fetch_deflock(urls=(DEFLOCK_US_URL,), min_count=1000) -> list:
    feats = []
    for url in urls:
        doc = json.loads(_maybe_gunzip(_http_get(url, timeout=300)))
        part = [x for x in (from_deflock(f) for f in doc.get("features", [])) if x]
        if len(part) < min_count:
            raise RuntimeError(f"deflock-data {url}: only {len(part)} cameras, refusing")
        feats.extend(part)
    return feats


def overpass_query(bbox) -> str:
    w, s, e, n = bbox
    b = f"{s},{w},{n},{e}"
    return (f'[out:json][timeout:180];(node["man_made"="surveillance"]["surveillance:type"="ALPR"]({b});'
            f'way["man_made"="surveillance"]["surveillance:type"="ALPR"]({b}););out meta;>;out skel qt;')


def features_from_overpass(doc: dict) -> list:
    els = doc.get("elements", [])
    nodes = {e["id"]: (e["lon"], e["lat"]) for e in els if e.get("type") == "node" and "lat" in e}
    out = []
    for e in els:
        tags = e.get("tags") or {}
        if not is_alpr(tags):
            continue
        if e["type"] == "node":
            lon, lat = e.get("lon"), e.get("lat")
        elif e["type"] == "way":
            pts = [nodes[i] for i in e.get("nodes", []) if i in nodes]
            if len(pts) > 1 and pts[0] == pts[-1]:
                pts = pts[:-1]
            if not pts:
                continue
            lon = sum(p[0] for p in pts) / len(pts)
            lat = sum(p[1] for p in pts) / len(pts)
        else:
            continue
        f = from_osm(e["type"], e["id"], tags, lon, lat, e.get("timestamp"))
        if f:
            out.append(f)
    return out


def fetch_overpass(bbox) -> list:
    data = urllib.parse.urlencode({"data": overpass_query(bbox)}).encode()
    errors = []
    for ep in OVERPASS_ENDPOINTS:
        try:
            doc = json.loads(_http_get(ep, data=data, timeout=200,
                                       headers={"Content-Type": "application/x-www-form-urlencoded"}))
            remark = str(doc.get("remark", ""))
            if any(w in remark.lower() for w in ("timed out", "runtime error", "out of memory")):
                raise RuntimeError(remark)
            return features_from_overpass(doc)
        except Exception as ex:  # noqa: BLE001 - try the next mirror
            errors.append(f"{ep}: {ex}")
    raise RuntimeError("all Overpass endpoints failed: " + "; ".join(errors))


def fetch_osm_cameras(bbox=None, deflock_urls=(DEFLOCK_US_URL,), log=print):
    """Fresh OSM ALPR cameras: deflock-data first, Overpass (bbox) as fallback.

    Returns (features, source_name). Features are not yet bbox-filtered when
    they come from deflock-data.
    """
    try:
        return fetch_deflock(deflock_urls), "deflock-data"
    except Exception as ex:  # noqa: BLE001
        log(f"deflock-data failed ({ex}); falling back to Overpass")
    if bbox is None:
        raise RuntimeError("deflock-data failed and no bbox for Overpass fallback")
    return fetch_overpass(bbox), "overpass"


def load_feed(src: str, token: str | None = None) -> list:
    """Load a camera feed (our schema) from a path or URL. Missing local file -> []."""
    if not src:
        return []
    if src.startswith(("http://", "https://")):
        headers = {"PRIVATE-TOKEN": token} if token else {}
        raw = _http_get(src, headers=headers, timeout=60)
    else:
        if not os.path.exists(src):
            return []
        with open(src, "rb") as fh:
            raw = fh.read()
    doc = json.loads(_maybe_gunzip(raw))
    if doc.get("type") != "FeatureCollection":
        raise ValueError(f"{src}: not a FeatureCollection")
    return [x for x in (normalise_feed_feature(f) for f in doc.get("features", [])) if x]


# ---------------------------------------------------------------------------
# Merge rule


def directions_agree(a, b) -> bool:
    if not a or not b:
        return True
    return any(angle_diff(x, y) <= MERGE_ANGLE_DEG for x in a for y in b)


def _union_dirs(a, b):
    out = list(a or [])
    for d in b or []:
        if all(angle_diff(d, x) > 0.5 for x in out):
            out.append(d)
    return out


class _Grid:
    def __init__(self, cell_deg=0.001):
        self.c = cell_deg
        self.cells = {}

    def key(self, lon, lat):
        return (math.floor(lon / self.c), math.floor(lat / self.c))

    def add(self, lon, lat, item):
        self.cells.setdefault(self.key(lon, lat), []).append(item)

    def near(self, lon, lat):
        kx, ky = self.key(lon, lat)
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                yield from self.cells.get((kx + dx, ky + dy), ())


def merge(*feature_lists) -> list:
    """Apply the merge rule. Higher-priority sources (osm > ghostkit > user) win on
    position and fields; directions are unioned, confidence is the maximum, and every
    source id is kept in `merged_ids`. Cameras from the same source never merge."""
    allf = [f for fl in feature_lists for f in fl]
    # Dedupe by id (last wins), then sort by source priority, stable.
    by_id = {}
    for f in allf:
        by_id[f["properties"]["id"]] = f
    ordered = sorted(by_id.values(), key=lambda f: SOURCE_PRIORITY.get(f["properties"]["source"], 9))
    grid = _Grid()
    kept = []
    for f in ordered:
        p = f["properties"]
        lon, lat = f["geometry"]["coordinates"]
        best, best_d = None, None
        for k in grid.near(lon, lat):
            kp = k["properties"]
            if p["source"] in k["_sources"]:
                continue
            klon, klat = k["geometry"]["coordinates"]
            d = haversine_m(lat, lon, klat, klon)
            if d <= MERGE_DISTANCE_M and directions_agree(kp.get("directions"), p.get("directions")) \
                    and (best_d is None or d < best_d):
                best, best_d = k, d
        if best is None:
            nf = {"type": "Feature", "geometry": dict(f["geometry"]), "properties": dict(p),
                  "_sources": {p["source"]}}
            kept.append(nf)
            grid.add(lon, lat, nf)
            continue
        bp = best["properties"]
        best["_sources"].add(p["source"])
        ids = bp.get("merged_ids") or [bp["id"]]
        if p["id"] not in ids:
            ids.append(p["id"])
        bp["merged_ids"] = ids
        dirs = _union_dirs(bp.get("directions"), p.get("directions"))
        if dirs:
            bp["directions"] = dirs
        conf = max(_confidence(bp), _confidence(p))
        if conf != _confidence({"source": bp["source"]}):
            bp["confidence"] = conf
        if p.get("verified"):
            bp["verified"] = True
        if p.get("last_seen") and str(p["last_seen"]) > str(bp.get("last_seen", "")):
            bp["last_seen"] = p["last_seen"]
        for k, v in p.items():
            if k not in bp and k not in ("id", "source", "confidence", "merged_ids"):
                bp[k] = v
    for k in kept:
        del k["_sources"]
    kept.sort(key=lambda f: f["properties"]["id"])
    return kept


def _confidence(p) -> float:
    if isinstance(p.get("confidence"), (int, float)):
        return float(p["confidence"])
    return 0.8 if p.get("source") == "ghostkit" else 1.0


# ---------------------------------------------------------------------------
# Region files and deltas


def now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def filter_bbox(features, bbox):
    return [f for f in features if in_bbox(*f["geometry"]["coordinates"], bbox)]


def region_cameras(osm, extra_feeds, bbox_buffered):
    """Merge sources and keep cameras inside the (buffered) region bbox."""
    return merge(filter_bbox(osm, bbox_buffered), *[filter_bbox(x, bbox_buffered) for x in extra_feeds])


def feature_collection(features, region=None, generated=None) -> dict:
    doc = {"type": "FeatureCollection", "schema": SCHEMA, "generated": generated or now_iso()}
    if region:
        doc["region"] = region
    doc["features"] = features
    return doc


def dumps(doc) -> bytes:
    return json.dumps(doc, separators=(",", ":"), ensure_ascii=False, sort_keys=False).encode()


def write_gz(path: str, doc) -> None:
    """Deterministic gzip (mtime 0) written atomically."""
    tmp = f"{path}.tmp-{os.getpid()}"
    buf = io.BytesIO()
    with gzip.GzipFile(fileobj=buf, mode="wb", mtime=0, compresslevel=9) as gz:
        gz.write(dumps(doc))
    with open(tmp, "wb") as fh:
        fh.write(buf.getvalue())
    os.replace(tmp, path)


def write_json(path: str, doc) -> None:
    tmp = f"{path}.tmp-{os.getpid()}"
    with open(tmp, "wb") as fh:
        fh.write(json.dumps(doc, indent=1).encode() + b"\n")
    os.replace(tmp, path)


def read_geojson(path: str) -> dict:
    with open(path, "rb") as fh:
        return json.loads(_maybe_gunzip(fh.read()))


def _canon(f) -> str:
    return json.dumps(f, sort_keys=True, separators=(",", ":"))


def diff(base: list, fresh: list):
    """Return (added_or_changed, removed_ids) to turn `base` into `fresh`."""
    b = {f["properties"]["id"]: f for f in base}
    n = {f["properties"]["id"]: f for f in fresh}
    added = [f for i, f in sorted(n.items()) if i not in b or _canon(f) != _canon(b[i])]
    removed = sorted(i for i in b if i not in n)
    return added, removed


def apply_delta(base: list, delta: dict) -> list:
    """What the app does: drop removed ids, add/replace added ones."""
    out = {f["properties"]["id"]: f for f in base}
    for i in delta.get("removed", []):
        out.pop(i, None)
    for f in delta.get("added", []):
        out[f["properties"]["id"]] = f
    return [out[k] for k in sorted(out)]


def make_delta(region, base_build, base, fresh, generated=None) -> dict:
    added, removed = diff(base, fresh)
    return {"schema": DELTA_SCHEMA, "region": region, "base_build": base_build,
            "generated": generated or now_iso(), "added": added, "removed": removed}


def validate_delta(d: dict) -> None:
    if d.get("schema") != DELTA_SCHEMA:
        raise ValueError("bad delta schema")
    for k in ("region", "base_build", "generated"):
        if not isinstance(d.get(k), str):
            raise ValueError(f"delta: {k} missing")
    if not isinstance(d.get("added"), list) or not isinstance(d.get("removed"), list):
        raise ValueError("delta: added/removed must be lists")
    for f in d["added"]:
        if normalise_feed_feature(f) is None:
            raise ValueError(f"delta: invalid feature {f.get('properties', {}).get('id')}")
    if not all(isinstance(i, str) for i in d["removed"]):
        raise ValueError("delta: removed must be ids")


def log(msg: str) -> None:
    print(f"{time.strftime('%Y-%m-%dT%H:%M:%S')} {msg}", file=sys.stderr, flush=True)

"""Region pack builder entry point: python -m blindspot_pipeline <command> ...

Runs inside the builder image (pipeline/Dockerfile), which has the Valhalla 3.9.2 tools,
osmium-tool, pyosmium and the pmtiles CLI. See pipeline/README.md.
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import resource
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.request

from . import cameras, manifest, regions, signing

PROTOMAPS_BUILDS = "https://build.protomaps.com"


def log(msg):
    cameras.log(msg)


def run(cmd, **kw):
    log("$ " + " ".join(str(c) for c in cmd))
    subprocess.run([str(c) for c in cmd], check=True, **kw)


def download(url, path):
    if os.path.exists(path):
        log(f"have {path}")
        return path
    os.makedirs(os.path.dirname(path), exist_ok=True)
    run(["curl", "-fSL", "--retry", "5", "-C", "-", "-o", path + ".part", url])
    os.replace(path + ".part", path)
    return path


def pbf_timestamp(pbf):
    try:
        import osmium
        h = osmium.io.Reader(pbf, osmium.osm.osm_entity_bits.NOTHING).header()
        ts = h.get("osmosis_replication_timestamp")
        return ts or None
    except Exception:  # noqa: BLE001
        return None


def today():
    return dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d")


def parse_bbox(s):
    v = [float(x) for x in s.split(",")]
    if len(v) != 4:
        raise argparse.ArgumentTypeError("bbox is w,s,e,n")
    return v


# ---------------------------------------------------------------------------
# Valhalla


def valhalla_config(work, tile_dir, extract=None, concurrency=None, max_cache_mb=None):
    cfg_path = os.path.join(work, "valhalla.json")
    cmd = ["valhalla_build_config",
           "--mjolnir-tile-dir", tile_dir,
           "--mjolnir-tile-extract", extract or os.path.join(work, "tiles.tar"),
           "--mjolnir-admin", os.path.join(work, "admins.sqlite"),
           "--mjolnir-timezone", os.path.join(work, "timezones.sqlite"),
           "--mjolnir-concurrency", str(concurrency or os.cpu_count())]
    if max_cache_mb:
        # Per-thread tile cache during the build (default 1 GB x threads).
        cmd += ["--mjolnir-max-cache-size", str(max_cache_mb * 1024 * 1024)]
    out = subprocess.run(cmd, check=True, capture_output=True, text=True).stdout
    with open(cfg_path, "w") as fh:
        fh.write(out)
    return cfg_path


def cmd_valhalla(a):
    """Build a Valhalla tileset (with admin + timezone data) from one or more PBFs."""
    work = os.path.abspath(a.work)
    os.makedirs(work, exist_ok=True)
    tile_dir = os.path.join(work, "tiles")
    pbfs = [os.path.abspath(p) for p in a.pbf]
    if len(pbfs) > 1:
        merged = os.path.join(work, "merged.osm.pbf")
        if not os.path.exists(merged):
            # Keep only the newest version of objects present in several inputs.
            run(["bash", "-c", 'osmium merge -H -f pbf -o - "${@:2}" | osmium time-filter -F pbf - '
                 '--overwrite -o "$1"', "_", merged, *pbfs])
        pbfs = [merged]
    cfg = valhalla_config(work, tile_dir, concurrency=a.concurrency,
                          max_cache_mb=getattr(a, "max_cache_mb", None))
    t0 = time.time()
    stats = {"pbf": pbfs, "started": cameras.now_iso()}
    tz = os.path.join(work, "timezones.sqlite")
    if not os.path.exists(tz):
        with open(tz + ".part", "wb") as fh:
            subprocess.run(["valhalla_build_timezones"], check=True, stdout=fh, cwd=work)
        os.replace(tz + ".part", tz)
    stats["timezones_s"] = round(time.time() - t0)
    admins = os.path.join(work, "admins.sqlite")
    if a.admin_db:
        shutil.copyfile(a.admin_db, admins)
    else:
        # State extracts carry incomplete boundary relations (no polygons), so build the admin
        # DB from a PBF that has them whole (the merged US PBF) when given --admin-pbf.
        run(["valhalla_build_admins", "-c", cfg, *([os.path.abspath(x) for x in a.admin_pbf] or pbfs)],
            cwd=work)
    stats["admins"] = admin_summary(admins)
    stats["admins_s"] = round(time.time() - t0)
    if not stats["admins"]["countries"]:
        log("WARNING: admins.sqlite has no country polygons; country/state data will be missing")
    if os.path.exists(tile_dir):
        shutil.rmtree(tile_dir)
    run(["valhalla_build_tiles", "-c", cfg, *pbfs], cwd=work)
    stats["total_s"] = round(time.time() - t0)
    stats["peak_rss_mb"] = round(resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss / 1024)
    stats["tiles_bytes"] = sum(os.path.getsize(os.path.join(r, f))
                               for r, _, fs in os.walk(tile_dir) for f in fs)
    stats["valhalla_build"] = a.build_id or today()
    with open(os.path.join(work, "tileset.json"), "w") as fh:
        json.dump(stats, fh, indent=1)
    log(f"tileset done: {json.dumps(stats)}")


def admin_summary(path):
    import sqlite3
    try:
        db = sqlite3.connect(path)
        rows = db.execute("SELECT admin_level, name FROM admins").fetchall()
        db.close()
    except Exception:  # noqa: BLE001
        rows = []
    return {"countries": sorted({n for lvl, n in rows if lvl == 2}),
            "states": len([1 for lvl, _ in rows if lvl == 4])}


def cut_valhalla(tileset_work, bbox, out_tar):
    """Cut every tile intersecting bbox into an uncompressed tar with valhalla_build_extract
    (tile dir layout plus Valhalla's index.bin, so the app can mmap it as mjolnir.tile_extract)."""
    cfg = os.path.join(tileset_work, "valhalla.json")
    with open(cfg) as fh:
        conf = json.load(fh)
    conf["mjolnir"]["tile_extract"] = os.path.abspath(out_tar)
    cut_cfg = os.path.abspath(out_tar) + ".json"
    with open(cut_cfg, "w") as fh:
        json.dump(conf, fh)
    bb = ",".join(f"{x:.6f}" for x in bbox)
    try:
        run(["valhalla_build_extract", "-c", cut_cfg, "-b", bb, "-O", "-v"])
    finally:
        os.remove(cut_cfg)
    with tarfile.open(out_tar) as tf:
        names = [m.name for m in tf.getmembers()]
    tiles = [n for n in names if n.endswith(".gph")]
    if not tiles:
        raise RuntimeError("valhalla.tar has no tiles")
    return len(tiles)


# ---------------------------------------------------------------------------
# Basemap


def latest_protomaps(max_back=10):
    d = dt.datetime.now(dt.timezone.utc).date()
    for i in range(max_back):
        url = f"{PROTOMAPS_BUILDS}/{(d - dt.timedelta(days=i)).strftime('%Y%m%d')}.pmtiles"
        req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": cameras.USER_AGENT})
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                if r.status == 200:
                    return url
        except Exception:  # noqa: BLE001
            continue
    raise RuntimeError("no Protomaps daily build found")


def build_basemap(bbox, out, maxzoom, source=None):
    source = source or latest_protomaps()
    bb = ",".join(f"{x:.6f}" for x in bbox)
    if os.path.exists(out):
        os.remove(out)
    run(["pmtiles", "extract", source, out, f"--bbox={bb}", f"--maxzoom={maxzoom}",
         "--download-threads=8"])
    return source


# ---------------------------------------------------------------------------
# Cameras


def build_cameras(region, bbox_buf, out, ghostkit=None, ghostkit_token=None, osm=None):
    if osm is None:
        osm, src = cameras.fetch_osm_cameras(bbox_buf, log=log)
    else:
        src = "given"
    gk = []
    try:
        gk = cameras.load_feed(ghostkit, ghostkit_token) if ghostkit else []
    except Exception as ex:  # noqa: BLE001 - Ghost Kit is optional
        log(f"Ghost Kit feed unavailable ({ex}); continuing without it")
    feats = cameras.region_cameras(osm, [gk], bbox_buf)
    cameras.write_gz(out, cameras.feature_collection(feats, region=region))
    log(f"cameras: {len(feats)} ({src}, ghost kit {len(gk)})")
    return len(feats)


# ---------------------------------------------------------------------------
# Region pack


def region_bbox(a, work):
    if a.bbox:
        return a.bbox
    poly = os.path.join(work, f"{a.region}.poly")
    download(regions.poly_url(a.region), poly)
    with open(poly) as fh:
        return regions.poly_bbox(fh.read())


def cmd_region(a):
    from . import search
    work = os.path.abspath(os.path.join(a.work, a.region))
    os.makedirs(work, exist_ok=True)
    out = os.path.abspath(os.path.join(a.out, a.region))
    stage = out + ".building"
    if os.path.exists(stage):
        shutil.rmtree(stage)
    os.makedirs(stage)
    name = a.name or regions.STATES.get(a.region, (a.region.replace("-", " ").title(),))[0]
    build_id = a.build_id or today()
    bbox = [round(x, 6) for x in region_bbox(a, work)]
    bbox_buf = cameras.buffer_bbox(bbox, a.margin_km)
    pbf = a.pbf or download(regions.pbf_url(a.region), os.path.join(a.work, "src", f"{a.region}-latest.osm.pbf"))
    if a.clip:
        clipped = os.path.join(work, "clip.osm.pbf")
        run(["osmium", "extract", "--overwrite", "-s", "smart", "-S", "types=multipolygon,boundary", "-b",
             ",".join(str(x) for x in bbox_buf), "-o", clipped, pbf])
        pbf = clipped
    osm_ts = pbf_timestamp(pbf)
    timings = {}

    t = time.time()
    tileset = a.tileset
    valhalla_build = a.valhalla_build
    if not tileset:
        tileset = os.path.join(work, "valhalla")
        cmd_valhalla(argparse.Namespace(work=tileset, pbf=[pbf], concurrency=a.concurrency,
                                        build_id=f"{build_id}-{a.region}", admin_pbf=[],
                                        admin_db=a.admin_db))
    if not valhalla_build:
        with open(os.path.join(tileset, "tileset.json")) as fh:
            valhalla_build = json.load(fh)["valhalla_build"]
    ntiles = cut_valhalla(tileset, bbox_buf, os.path.join(stage, "valhalla.tar"))
    timings["valhalla_s"] = round(time.time() - t)

    t = time.time()
    src = build_basemap(bbox, os.path.join(stage, "basemap.pmtiles"), a.maxzoom, a.basemap_source)
    timings["basemap_s"] = round(time.time() - t)

    t = time.time()
    s = search.build(pbf, os.path.join(stage, "search.sqlite"), a.region, build_id, osm_ts, bbox_buf)
    osm_ts = osm_ts or s["osm_timestamp"]
    timings["search_s"] = round(time.time() - t)

    t = time.time()
    osm_override = None
    if a.cameras_from:
        osm_override = cameras.read_geojson(a.cameras_from)["features"]
    ncams = build_cameras(a.region, bbox_buf, os.path.join(stage, "cameras.geojson.gz"),
                          a.ghostkit, os.environ.get("GHOSTKIT_TOKEN"), osm_override)
    timings["cameras_s"] = round(time.time() - t)

    key = signing.load_private(a.key)
    m = manifest.build_manifest(stage, a.region, name, build_id, osm_ts or "", bbox, valhalla_build, ncams)
    manifest.write_signed(stage, m, key)
    manifest.verify_pack(stage, key.public_key())
    report = {"region": a.region, "build": build_id, "tiles": ntiles, "basemap_source": src,
              "search": s["counts"], "addr_rows": s["addr"], "timings": timings,
              "sizes": {f: v["size"] for f, v in m["files"].items()}}
    with open(os.path.join(work, f"build-{build_id}.json"), "w") as fh:
        json.dump(report, fh, indent=1)
    # Swap into place: <out>/<region> = latest; the old one becomes <out>/<region>/previous.
    if os.path.exists(out):
        prev = stage + "/previous"
        os.makedirs(prev)
        for f in os.listdir(out):
            if f != "previous":
                shutil.move(os.path.join(out, f), os.path.join(prev, f))
        shutil.rmtree(out)
    os.replace(stage, out)
    log(f"pack ready: {out} {json.dumps(report)}")


def cmd_index(a):
    idx = manifest.build_index(a.packs)
    cameras.write_json(os.path.join(a.packs, "index.json"), idx)
    log(f"index: {len(idx['regions'])} regions")


def cmd_zip(a):
    from . import zipdb
    n = zipdb.build(a.out, a.cache, a.year)
    log(f"zip.sqlite: {n} ZCTAs")


def cmd_keygen(a):
    key = signing.generate(a.key)
    pub = signing.public_b64(key)
    with open(a.pub, "w") as fh:
        fh.write(pub + "\n")
    log(f"key written to {a.key} (0600); public key {pub} -> {a.pub}")


def cmd_verify(a):
    pub = signing.load_public(a.pub)
    for d in a.pack:
        m = manifest.verify_pack(d, pub)
        print(f"OK {d}: {m['region']} build {m['build']} cameras {m['cameras']}")


def cmd_cameras(a):
    build_cameras(a.region, a.bbox, a.out, a.ghostkit, os.environ.get("GHOSTKIT_TOKEN"))


def main(argv=None):
    p = argparse.ArgumentParser(prog="blindspot_pipeline")
    sub = p.add_subparsers(dest="cmd", required=True)

    v = sub.add_parser("valhalla", help="build a Valhalla tileset from PBF(s)")
    v.add_argument("--work", required=True)
    v.add_argument("--pbf", action="append", required=True)
    v.add_argument("--concurrency", type=int)
    v.add_argument("--build-id", help="valhalla_build id (default: today)")
    v.add_argument("--admin-pbf", action="append", default=[],
                   help="PBF(s) with complete admin boundaries (default: the input PBFs)")
    v.add_argument("--admin-db", help="reuse an existing admins.sqlite")
    v.add_argument("--max-cache-mb", type=int, help="per-thread tile cache (Valhalla default 1024)")
    v.set_defaults(fn=cmd_valhalla)

    r = sub.add_parser("region", help="build one region pack")
    r.add_argument("region")
    r.add_argument("--name")
    r.add_argument("--bbox", type=parse_bbox, help="w,s,e,n (default: Geofabrik .poly bbox)")
    r.add_argument("--pbf", help="region PBF (default: download from Geofabrik)")
    r.add_argument("--clip", action="store_true", help="clip the PBF to bbox+margin first")
    r.add_argument("--tileset", help="work dir of a `valhalla` build (default: build from the region PBF)")
    r.add_argument("--valhalla-build")
    r.add_argument("--build-id")
    r.add_argument("--margin-km", type=float, default=10.0)
    r.add_argument("--maxzoom", type=int, default=15)
    r.add_argument("--basemap-source", help="Protomaps planet URL/path (default: newest daily build)")
    r.add_argument("--ghostkit", default=os.environ.get("GHOSTKIT_FEED", ""))
    r.add_argument("--cameras-from", help="use this GeoJSON (our schema) instead of fetching OSM cameras")
    r.add_argument("--work", default="/build/work")
    r.add_argument("--out", default="/build/out/packs")
    r.add_argument("--key", default=os.environ.get("BLINDSPOT_SIGNING_KEY", "/keys/pack-signing.key"))
    r.add_argument("--concurrency", type=int)
    r.add_argument("--admin-db", help="admins.sqlite for a standalone Valhalla build "
                                      "(e.g. from the US tileset); default: built from --pbf")
    r.set_defaults(fn=cmd_region)

    i = sub.add_parser("index", help="write index.json from published manifests")
    i.add_argument("--packs", default="/build/out/packs")
    i.set_defaults(fn=cmd_index)

    z = sub.add_parser("zip", help="build us/zip.sqlite")
    z.add_argument("--out", default="/build/out/packs/us/zip.sqlite")
    z.add_argument("--cache", default="/build/work/census")
    z.add_argument("--year", type=int, default=2025)
    z.set_defaults(fn=cmd_zip)

    k = sub.add_parser("keygen", help="generate the Ed25519 signing key (once)")
    k.add_argument("--key", required=True)
    k.add_argument("--pub", required=True)
    k.set_defaults(fn=cmd_keygen)

    ve = sub.add_parser("verify", help="verify pack signatures and hashes")
    ve.add_argument("--pub", required=True)
    ve.add_argument("pack", nargs="+")
    ve.set_defaults(fn=cmd_verify)

    c = sub.add_parser("cameras", help="build a cameras.geojson.gz for a bbox")
    c.add_argument("region")
    c.add_argument("--bbox", type=parse_bbox, required=True)
    c.add_argument("--out", required=True)
    c.add_argument("--ghostkit", default=os.environ.get("GHOSTKIT_FEED", ""))
    c.set_defaults(fn=cmd_cameras)

    a = p.parse_args(argv)
    a.fn(a)


if __name__ == "__main__":
    sys.exit(main())

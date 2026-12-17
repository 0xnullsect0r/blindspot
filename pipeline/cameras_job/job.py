"""Hourly camera refresh (service `blindspot-cameras`).

For every published region under PACKS_DIR (a directory holding <region>/manifest.json):
fetch fresh OSM ALPR cameras (deflock-data, Overpass fallback), merge Ghost Kit's feed, diff
against the pack's cameras.geojson.gz and write only
  <region>/cameras-<region>.delta.json.gz   and   <region>/status.json
It never writes signed files (manifest, pack files) or index.json.

Environment:
  PACKS_DIR         packs root (default /data)
  GHOSTKIT_FEED     URL or path of Ghost Kit's feed (optional)
  GHOSTKIT_TOKEN    GitLab token for a private GHOSTKIT_FEED URL (optional; sent as PRIVATE-TOKEN;
                    leave unset for the public GitHub feed)
  DEFLOCK_URLS      comma-separated deflock-data GeoJSON URLs (default: US hourly)
  (--loop runs once at start, then every INTERVAL_SECONDS; without it, one run and exit)
  INTERVAL_SECONDS  with --loop: seconds between runs, aligned to the clock (default 3600)
  RUN_AT_MINUTE     with --loop: minute past the hour to run (default 20; deflock-data lands ~:05-:15)
  MIN_RATIO         refuse a refresh whose camera count is below this share of the pack's (default 0.5)
"""
from __future__ import annotations

import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from blindspot_pipeline import cameras as c  # noqa: E402


def regions(packs_dir):
    for d in sorted(os.listdir(packs_dir)):
        mp = os.path.join(packs_dir, d, "manifest.json")
        if os.path.isfile(mp) and not d.startswith("."):
            with open(mp) as fh:
                yield d, json.load(fh)


def refresh(packs_dir, osm, ghostkit, min_ratio=0.5, generated=None):
    """Write deltas + status for every region. Returns {region: result}."""
    results = {}
    for region, m in regions(packs_dir):
        rdir = os.path.join(packs_dir, region)
        try:
            base = c.read_geojson(os.path.join(rdir, "cameras.geojson.gz"))["features"]
            bbox_buf = c.buffer_bbox(m["bbox"], 10.0)
            osm_r = osm(bbox_buf)
            fresh = c.region_cameras(osm_r, [ghostkit], bbox_buf)
            if base and len(fresh) < min_ratio * len(base):
                raise RuntimeError(f"only {len(fresh)} cameras vs {len(base)} in the pack; keeping the old delta")
            delta = c.make_delta(region, m["build"], base, fresh, generated)
            c.validate_delta(delta)
            c.write_gz(os.path.join(rdir, f"cameras-{region}.delta.json.gz"), delta)
            c.write_json(os.path.join(rdir, "status.json"),
                         {"cameras": len(fresh), "cameras_updated": delta["generated"], "build": m["build"]})
            results[region] = {"cameras": len(fresh), "added": len(delta["added"]),
                               "removed": len(delta["removed"])}
            c.log(f"{region}: {results[region]}")
        except Exception as ex:  # noqa: BLE001 - one bad region must not block the others
            results[region] = {"error": str(ex)}
            c.log(f"{region}: FAILED {ex}")
    return results


def run_once():
    packs = os.environ.get("PACKS_DIR", "/data")
    urls = [u for u in os.environ.get("DEFLOCK_URLS", c.DEFLOCK_US_URL).split(",") if u]
    gk_src = os.environ.get("GHOSTKIT_FEED", "")
    try:
        gk = c.load_feed(gk_src, os.environ.get("GHOSTKIT_TOKEN") or None)
    except Exception as ex:  # noqa: BLE001 - Ghost Kit is optional
        c.log(f"Ghost Kit feed unavailable ({ex}); continuing without it")
        gk = []
    cache = {}

    def osm(bbox):
        # deflock-data once per run (whole US), Overpass per region only if it failed.
        if "deflock" not in cache:
            try:
                cache["deflock"] = c.fetch_deflock(urls)
                c.log(f"deflock-data: {len(cache['deflock'])} cameras")
            except Exception as ex:  # noqa: BLE001
                c.log(f"deflock-data failed ({ex}); using Overpass per region")
                cache["deflock"] = None
        if cache["deflock"] is not None:
            return cache["deflock"]
        return c.fetch_overpass(bbox)

    res = refresh(packs, osm, gk, float(os.environ.get("MIN_RATIO", "0.5")))
    return 0 if res and all("error" not in r for r in res.values()) else 1


def main(argv):
    if "--loop" not in argv:
        return run_once()
    interval = int(os.environ.get("INTERVAL_SECONDS", "3600"))
    at = int(os.environ.get("RUN_AT_MINUTE", "20")) * 60
    run_once()
    while True:
        now = time.time()
        nxt = (now - at) // interval * interval + interval + at
        c.log(f"next run in {int(nxt - now)} s")
        time.sleep(max(1, nxt - now))
        run_once()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

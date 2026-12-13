"""manifest.json, manifest.json.sig and index.json (docs/spec/packs.md)."""
from __future__ import annotations

import hashlib
import json
import os

from . import signing
from .cameras import now_iso

PACK_SCHEMA = "blindspot-pack/1"
INDEX_SCHEMA = "blindspot-index/1"
PACK_FILES = ("valhalla.tar", "basemap.pmtiles", "search.sqlite", "cameras.geojson.gz")


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def build_manifest(pack_dir, region, name, build, osm_timestamp, bbox, valhalla_build, cameras) -> dict:
    files = {}
    for f in PACK_FILES:
        p = os.path.join(pack_dir, f)
        files[f] = {"size": os.path.getsize(p), "sha256": sha256_file(p)}
    return {"schema": PACK_SCHEMA, "region": region, "name": name, "build": build,
            "osm_timestamp": osm_timestamp, "bbox": [round(x, 6) for x in bbox],
            "valhalla_build": valhalla_build, "cameras": cameras, "files": files}


def manifest_bytes(m: dict) -> bytes:
    return json.dumps(m, indent=1, ensure_ascii=False).encode() + b"\n"


def write_signed(pack_dir: str, manifest: dict, key) -> None:
    data = manifest_bytes(manifest)
    with open(os.path.join(pack_dir, "manifest.json"), "wb") as fh:
        fh.write(data)
    with open(os.path.join(pack_dir, "manifest.json.sig"), "w") as fh:
        fh.write(signing.sign(key, data) + "\n")


def verify_pack(pack_dir: str, pub, check_files=True) -> dict:
    """Verify like the app does. Raises ValueError on any failure; returns the manifest."""
    with open(os.path.join(pack_dir, "manifest.json"), "rb") as fh:
        data = fh.read()
    with open(os.path.join(pack_dir, "manifest.json.sig")) as fh:
        sig = fh.read()
    if not signing.verify(pub, data, sig):
        raise ValueError(f"{pack_dir}: bad manifest signature")
    m = json.loads(data)
    if m.get("schema") != PACK_SCHEMA:
        raise ValueError("bad manifest schema")
    if check_files:
        for f, meta in m["files"].items():
            p = os.path.join(pack_dir, f)
            if os.path.getsize(p) != meta["size"] or sha256_file(p) != meta["sha256"]:
                raise ValueError(f"{p}: size/sha256 mismatch")
    return m


def build_index(packs_root: str) -> dict:
    """index.json from every <region>/manifest.json under packs_root."""
    regions = []
    for d in sorted(os.listdir(packs_root)):
        mp = os.path.join(packs_root, d, "manifest.json")
        if not os.path.isfile(mp):
            continue
        with open(mp) as fh:
            m = json.load(fh)
        regions.append({"id": m["region"], "name": m["name"], "bbox": m["bbox"],
                        "size": sum(f["size"] for f in m["files"].values()),
                        "cameras": m["cameras"], "build": m["build"]})
    build = max((r["build"] for r in regions), default="")
    return {"schema": INDEX_SCHEMA, "build": build, "generated": now_iso(), "regions": regions}

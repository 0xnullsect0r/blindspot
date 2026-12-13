"""us/zip.sqlite from the Census ZCTA gazetteer (public domain).

`zip(zip, lat, lon, state)`: ZCTA internal point; `state` is the USPS code of the state holding
most of the ZCTA's land area (Census 2020 ZCTA-to-county relationship file).
"""
from __future__ import annotations

import csv
import io
import os
import sqlite3
import urllib.request
import zipfile

from .regions import FIPS_TO_USPS

GAZETTEER_URL = ("https://www2.census.gov/geo/docs/maps-data/data/gazetteer/{year}_Gazetteer/"
                 "{year}_Gaz_zcta_national.zip")
REL_URL = "https://www2.census.gov/geo/docs/maps-data/data/rel2020/zcta520/tab20_zcta520_county20_natl.txt"


def _get(url, cache):
    if not os.path.exists(cache):
        req = urllib.request.Request(url, headers={"User-Agent": "blindspot-pipeline/1.0"})
        with urllib.request.urlopen(req, timeout=300) as r, open(cache + ".part", "wb") as fh:
            fh.write(r.read())
        os.replace(cache + ".part", cache)
    with open(cache, "rb") as fh:
        return fh.read()


def parse_gazetteer(text: str):
    delim = "|" if "|" in text.split("\n", 1)[0] else "\t"  # 2025 switched from tabs to pipes
    rows = csv.reader(io.StringIO(text), delimiter=delim)
    header = [h.strip() for h in next(rows)]
    gi, la, lo = header.index("GEOID"), header.index("INTPTLAT"), header.index("INTPTLONG")
    for r in rows:
        if len(r) > max(gi, la, lo):
            yield r[gi].strip(), float(r[la]), float(r[lo])


def parse_relationship(text: str) -> dict:
    """ZCTA -> state USPS code with the largest land-area share."""
    rows = csv.reader(io.StringIO(text), delimiter="|")
    header = next(rows)
    hz, hc, ha = header.index("GEOID_ZCTA5_20"), header.index("GEOID_COUNTY_20"), header.index("AREALAND_PART")
    area = {}
    for r in rows:
        z = r[hz].strip()
        if not z:
            continue
        st = FIPS_TO_USPS.get(r[hc][:2])
        if not st:
            continue
        a = area.setdefault(z, {})
        a[st] = a.get(st, 0) + int(r[ha] or 0)
    return {z: max(s.items(), key=lambda kv: kv[1])[0] for z, s in area.items()}


def build(out_path: str, cache_dir: str, year: int = 2025) -> int:
    os.makedirs(cache_dir, exist_ok=True)
    zbytes = _get(GAZETTEER_URL.format(year=year), os.path.join(cache_dir, f"{year}_Gaz_zcta_national.zip"))
    with zipfile.ZipFile(io.BytesIO(zbytes)) as zf:
        name = next(n for n in zf.namelist() if n.endswith(".txt"))
        gaz = zf.read(name).decode("utf-8-sig")
    rel = _get(REL_URL, os.path.join(cache_dir, "tab20_zcta520_county20_natl.txt")).decode("utf-8-sig")
    states = parse_relationship(rel)
    return write(out_path, parse_gazetteer(gaz), states)


def write(out_path, gaz_rows, states) -> int:
    if os.path.exists(out_path):
        os.remove(out_path)
    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    db = sqlite3.connect(out_path)
    db.execute("CREATE TABLE zip(zip TEXT PRIMARY KEY, lat REAL, lon REAL, state TEXT)")
    rows = sorted((z, round(la, 6), round(lo, 6), states.get(z)) for z, la, lo in gaz_rows)
    db.executemany("INSERT INTO zip VALUES (?,?,?,?)", rows)
    db.commit()
    db.execute("VACUUM")
    db.close()
    return len(rows)

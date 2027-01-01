"""search.sqlite contents, built from a tiny hand-made OSM extract."""
import sqlite3

import pytest

from blindspot_pipeline import search

OSM = """<?xml version='1.0' encoding='UTF-8'?>
<osm version="0.6" generator="test">
 <node id="1" version="1" timestamp="2026-11-30T21:00:00Z" lat="45.2101" lon="-123.1987">
  <tag k="place" v="city"/><tag k="name" v="McMinnville"/><tag k="population" v="34000"/></node>
 <node id="2" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2300" lon="-123.0700">
  <tag k="place" v="town"/><tag k="name" v="Lafayette"/></node>
 <node id="10" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2100" lon="-123.2000"/>
 <node id="11" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2100" lon="-123.1950"/>
 <node id="12" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2100" lon="-123.1900"/>
 <node id="13" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2200" lon="-123.1900"/>
 <node id="14" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2200" lon="-123.1850"/>
 <node id="20" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2102" lon="-123.1960">
  <tag k="addr:housenumber" v="611"/><tag k="addr:street" v="NE Third Street"/>
  <tag k="addr:postcode" v="97128"/></node>
 <node id="21" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2104" lon="-123.1955">
  <tag k="amenity" v="cafe"/><tag k="name" v="Café Crème"/></node>
 <node id="22" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2105" lon="-123.1950">
  <tag k="amenity" v="bench"/></node>
 <node id="30" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2110" lon="-123.1940"/>
 <node id="31" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2110" lon="-123.1930"/>
 <node id="32" version="1" timestamp="2026-11-01T00:00:00Z" lat="45.2115" lon="-123.1930"/>
 <way id="100" version="1" timestamp="2026-11-01T00:00:00Z">
  <nd ref="10"/><nd ref="11"/><nd ref="12"/><tag k="highway" v="residential"/><tag k="name" v="NE Third Street"/></way>
 <way id="101" version="1" timestamp="2026-11-01T00:00:00Z">
  <nd ref="12"/><nd ref="13"/><tag k="highway" v="residential"/><tag k="name" v="NE Third Street"/></way>
 <way id="102" version="1" timestamp="2026-11-01T00:00:00Z">
  <nd ref="13"/><nd ref="14"/><tag k="highway" v="service"/></way>
 <way id="103" version="1" timestamp="2026-11-01T00:00:00Z">
  <nd ref="30"/><nd ref="31"/><nd ref="32"/><nd ref="30"/><tag k="building" v="yes"/>
  <tag k="addr:housenumber" v="200"/><tag k="addr:street" v="NE Baker Street"/><tag k="addr:city" v="McMinnville"/>
  <tag k="shop" v="books"/><tag k="name" v="Third Street Books"/></way>
</osm>
"""


@pytest.fixture(scope="module")
def db(tmp_path_factory):
    d = tmp_path_factory.mktemp("s")
    src = d / "tiny.osm"
    src.write_text(OSM)
    out = d / "search.sqlite"
    info = search.build(str(src), str(out), "mcminnville", "2026-12-12")
    assert info["osm_timestamp"] == "2026-11-30T21:00:00Z"
    return sqlite3.connect(out)


def test_schema(db):
    tables = {r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type IN ('table','index')")}
    assert {"place", "place_fts", "addr", "meta", "addr_cell"} <= tables
    cols = [r[1] for r in db.execute("PRAGMA table_info(place)")]
    assert cols == ["id", "name", "kind", "lat", "lon", "rank", "city", "street", "housenumber", "postcode", "cat"]
    assert "place_cat" in tables


def test_poi_categories(db):
    cats = dict(db.execute("SELECT name, cat FROM place WHERE kind = 'poi'"))
    assert cats["Café Crème"] == "amenity=cafe"
    assert cats["Third Street Books"] == "shop=books"  # the shop tag, not building=yes
    assert db.execute("SELECT count(*) FROM place WHERE kind != 'poi' AND cat IS NOT NULL").fetchone()[0] == 0


def test_places_streets_addresses_pois(db):
    rows = {(r[0], r[1]): r for r in db.execute("SELECT name, kind, city, street, housenumber, postcode, rank FROM place")}
    assert ("McMinnville", "city") in rows and ("Lafayette", "town") in rows
    assert rows[("McMinnville", "city")][6] > rows[("Lafayette", "town")][6]
    # Two segments of one named street in one city -> one row; unnamed service road -> none.
    assert sum(1 for k in rows if k[1] == "street") == 1
    assert rows[("NE Third Street", "street")][2] == "McMinnville"
    assert rows[("611 NE Third Street", "address")][2:6] == ("McMinnville", "NE Third Street", "611", "97128")
    assert rows[("200 NE Baker Street", "address")][2] == "McMinnville"
    assert ("Café Crème", "poi") in rows and ("Third Street Books", "poi") in rows
    assert not any(k[1] == "poi" and k[0] is None for k in rows)  # unnamed bench skipped


def test_fts(db):
    def q(s):
        return [r[0] for r in db.execute(
            "SELECT p.name FROM place_fts f JOIN place p ON p.id = f.rowid WHERE place_fts MATCH ? "
            "ORDER BY p.rank DESC", (s,))]
    assert q("mcminn*")[0] == "McMinnville"
    assert "Café Crème" in q("cafe")            # diacritics removed
    assert "611 NE Third Street" in q("611 third")
    assert "Third Street Books" in q("books")


def test_reverse_geocode_cell_query(db):
    lat, lon = 45.2101, -123.1958
    cy, cx = int(lat * 100), int(lon * 100)
    rows = db.execute(
        "SELECT label, (lat-?)*(lat-?)+(lon-?)*(lon-?) AS d FROM addr "
        "WHERE CAST(lat * 100 AS INTEGER) BETWEEN ? AND ? AND CAST(lon * 100 AS INTEGER) BETWEEN ? AND ? "
        "ORDER BY d LIMIT 1", (lat, lat, lon, lon, cy - 1, cy + 1, cx - 1, cx + 1)).fetchall()
    assert rows[0][0] == "611 NE Third Street, McMinnville"
    plan = " ".join(r[3] for r in db.execute(
        "EXPLAIN QUERY PLAN SELECT label FROM addr WHERE CAST(lat * 100 AS INTEGER) BETWEEN 1 AND 2 "
        "AND CAST(lon * 100 AS INTEGER) BETWEEN 1 AND 2"))
    assert "addr_cell" in plan
    assert db.execute("SELECT count(*) FROM addr WHERE label LIKE 'NE Third Street%'").fetchone()[0] >= 2


def test_meta(db):
    meta = dict(db.execute("SELECT key, value FROM meta"))
    assert meta["schema"] == "blindspot-search/1"
    assert meta["region"] == "mcminnville" and meta["build"] == "2026-12-12"
    assert meta["count_address"] == "2"

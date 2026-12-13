import gzip
import json

import pytest

from blindspot_pipeline import cameras as c


def cam(i, lon=0.0, **p):
    return {"type": "Feature", "geometry": {"type": "Point", "coordinates": [lon, 1.0]},
            "properties": {"id": i, "source": "osm", **p}}


def test_diff_added_changed_removed():
    base = [cam("osm:node/1"), cam("osm:node/2"), cam("osm:node/3", directions=[0])]
    fresh = [cam("osm:node/1"), cam("osm:node/3", directions=[90]), cam("osm:node/4")]
    added, removed = c.diff(base, fresh)
    assert [f["properties"]["id"] for f in added] == ["osm:node/3", "osm:node/4"]
    assert removed == ["osm:node/2"]


def test_delta_round_trip_and_schema(tmp_path):
    base = [cam("osm:node/1"), cam("osm:node/2")]
    fresh = [cam("osm:node/2", lon=0.5), cam("gk:9", source="ghostkit")]
    d = c.make_delta("oregon", "2026-12-01", base, fresh, generated="2026-12-12T22:00:00Z")
    c.validate_delta(d)
    assert d["schema"] == "blindspot-cameras-delta/1" and d["base_build"] == "2026-12-01"
    assert c.apply_delta(base, d) == sorted(fresh, key=lambda f: f["properties"]["id"])
    p = tmp_path / "cameras-oregon.delta.json.gz"
    c.write_gz(str(p), d)
    assert json.loads(gzip.decompress(p.read_bytes())) == d


def test_no_change_is_empty():
    base = [cam("osm:node/1")]
    d = c.make_delta("oregon", "b", base, [cam("osm:node/1")])
    assert d["added"] == [] and d["removed"] == []


def test_validate_rejects_bad():
    with pytest.raises(ValueError):
        c.validate_delta({"schema": "nope"})
    d = c.make_delta("oregon", "b", [], [cam("osm:node/1")])
    d["added"][0]["geometry"] = None
    with pytest.raises(ValueError):
        c.validate_delta(d)


def test_write_gz_is_deterministic(tmp_path):
    doc = c.feature_collection([cam("osm:node/1")], region="oregon", generated="2026-01-01T00:00:00Z")
    a, b = tmp_path / "a.gz", tmp_path / "b.gz"
    c.write_gz(str(a), doc)
    c.write_gz(str(b), doc)
    assert a.read_bytes() == b.read_bytes()

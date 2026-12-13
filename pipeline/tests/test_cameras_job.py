import gzip
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "cameras_job"))

import job  # noqa: E402

from blindspot_pipeline import cameras as c  # noqa: E402


def cam(i, lon=-123.2, lat=45.2, src="osm"):
    return {"type": "Feature", "geometry": {"type": "Point", "coordinates": [lon, lat]},
            "properties": {"id": i, "source": src}}


def setup_pack(root, region="mcminnville", cams=()):
    d = root / region
    d.mkdir(parents=True)
    (d / "manifest.json").write_text(json.dumps({"region": region, "build": "2026-12-12",
                                                 "bbox": [-123.3, 45.1, -123.1, 45.3]}))
    c.write_gz(str(d / "cameras.geojson.gz"), c.feature_collection(list(cams), region=region))
    return d


def test_refresh_writes_only_delta_and_status(tmp_path):
    d = setup_pack(tmp_path, cams=[cam("osm:node/1"), cam("osm:node/2")])
    before = {f: (d / f).read_bytes() for f in os.listdir(d)}
    fresh = [cam("osm:node/1"), cam("osm:node/3"), cam("osm:node/9", lon=0, lat=0)]  # last is outside
    res = job.refresh(str(tmp_path), lambda bbox: fresh, [cam("gk:x", lat=45.25, src="ghostkit")],
                      generated="2026-12-12T22:00:00Z")
    assert res == {"mcminnville": {"cameras": 3, "added": 2, "removed": 1}}
    assert {f: (d / f).read_bytes() for f in before} == before  # signed files untouched
    assert sorted(os.listdir(d)) == sorted(list(before) + ["cameras-mcminnville.delta.json.gz", "status.json"])
    delta = json.loads(gzip.decompress((d / "cameras-mcminnville.delta.json.gz").read_bytes()))
    assert delta["base_build"] == "2026-12-12" and delta["removed"] == ["osm:node/2"]
    assert sorted(f["properties"]["id"] for f in delta["added"]) == ["gk:x", "osm:node/3"]
    assert json.loads((d / "status.json").read_text()) == {
        "cameras": 3, "cameras_updated": "2026-12-12T22:00:00Z", "build": "2026-12-12"}


def test_refresh_refuses_truncated_data(tmp_path):
    d = setup_pack(tmp_path, cams=[cam(f"osm:node/{i}") for i in range(10)])
    res = job.refresh(str(tmp_path), lambda bbox: [cam("osm:node/1")], [])
    assert "error" in res["mcminnville"]
    assert not (d / "cameras-mcminnville.delta.json.gz").exists()

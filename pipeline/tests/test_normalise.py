from blindspot_pipeline import cameras as c


def tags(**kw):
    base = {"man_made": "surveillance", "surveillance:type": "ALPR"}
    base.update({k.replace("__", ":"): v for k, v in kw.items()})
    return base


def test_from_osm_maps_every_tag():
    f = c.from_osm("node", 123, tags(**{"camera__direction": "0;180", "manufacturer": "Flock Safety",
                                         "surveillance__operator": "City PD", "surveillance__model": "Falcon",
                                         "surveillance__zone": "traffic", "camera__mount": "pole",
                                         "ref": "A1", "start_date": "2024"}),
                   -123.2, 45.2, "2025-03-04T05:06:07Z")
    p = f["properties"]
    assert f["geometry"] == {"type": "Point", "coordinates": [-123.2, 45.2]}
    assert p == {"id": "osm:node/123", "source": "osm", "directions": [0, 180],
                 "brand": "Flock Safety", "operator": "City PD", "model": "Falcon", "zone": "traffic",
                 "mount": "pole", "ref": "A1", "start_date": "2024", "last_seen": "2025-03-04"}


def test_from_osm_prefers_plain_keys():
    p = c.from_osm("node", 1, tags(direction="NE", **{"camera__direction": "90", "brand": "Flock Safety",
                                                     "manufacturer": "Other", "operator": "A",
                                                     "surveillance__operator": "B"}), 0, 0)["properties"]
    assert p["directions"] == [45]
    assert p["brand"] == "Flock Safety"
    assert p["operator"] == "A"


def test_from_osm_rejects_non_alpr():
    assert c.from_osm("node", 1, {"man_made": "surveillance", "surveillance:type": "camera"}, 0, 0) is None
    assert c.from_osm("node", 1, tags(), None, 0) is None


def test_overpass_way_becomes_centroid():
    doc = {"elements": [
        {"type": "way", "id": 45, "nodes": [1, 2, 3, 1], "tags": tags(direction="45-135")},
        {"type": "node", "id": 1, "lat": 0.0, "lon": 0.0},
        {"type": "node", "id": 2, "lat": 0.0, "lon": 0.003},
        {"type": "node", "id": 3, "lat": 0.003, "lon": 0.0},
        {"type": "node", "id": 9, "lat": 1.0, "lon": 1.0, "tags": tags(), "timestamp": "2024-01-02T00:00:00Z"},
        {"type": "node", "id": 10, "lat": 1.0, "lon": 1.0, "tags": {"man_made": "surveillance"}},
    ]}
    fs = {f["properties"]["id"]: f for f in c.features_from_overpass(doc)}
    assert set(fs) == {"osm:way/45", "osm:node/9"}
    assert fs["osm:way/45"]["geometry"]["coordinates"] == [0.001, 0.001]
    assert fs["osm:way/45"]["properties"]["directions"] == [90]
    assert fs["osm:node/9"]["properties"]["last_seen"] == "2024-01-02"


def test_deflock_adapter():
    f = c.from_deflock({"type": "Feature", "geometry": {"type": "Point", "coordinates": [-101.9, 35.1]},
                        "properties": {"osmId": 31431226, "osmType": "node", "operator": "Amarillo PD",
                                       "brand": "Flock Safety", "direction": 270, "surveillanceZone": "traffic",
                                       "mountType": "pole", "osmTimestamp": "2024-12-27T22:33:51Z"}})
    assert f["properties"] == {"id": "osm:node/31431226", "source": "osm", "directions": [270],
                               "brand": "Flock Safety", "operator": "Amarillo PD", "zone": "traffic",
                               "mount": "pole", "last_seen": "2024-12-27"}
    multi = c.from_deflock({"geometry": {"coordinates": [0, 0]},
                            "properties": {"osmId": 1, "osmType": "way", "direction": 0, "directions": [0, 180]}})
    assert multi["properties"]["directions"] == [0, 180]
    assert c.from_deflock({"geometry": None, "properties": {}}) is None


def test_feed_feature_validation():
    ok = {"type": "Feature", "geometry": {"type": "Point", "coordinates": [1, 2]},
          "properties": {"id": "gk:7", "source": "weird", "directions": "0;90", "extra": 1}}
    f = c.normalise_feed_feature(ok)
    assert f["properties"]["source"] == "ghostkit"        # unknown source + gk: id
    assert f["properties"]["directions"] == [0, 90]
    assert f["properties"]["extra"] == 1                   # unknown properties kept
    assert c.normalise_feed_feature({**ok, "properties": {"id": "x:1", "source": "weird"}}) is None
    assert c.normalise_feed_feature({**ok, "geometry": {"type": "Point", "coordinates": [500, 2]}}) is None
    assert c.normalise_feed_feature({**ok, "geometry": None}) is None

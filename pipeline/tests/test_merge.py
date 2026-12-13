from blindspot_pipeline import cameras as c

M = 1 / 111320  # ~1 m in degrees of latitude


def cam(id_, source, dlat_m=0.0, dirs=None, **props):
    p = {"id": id_, "source": source, **props}
    if dirs is not None:
        p["directions"] = dirs
    return {"type": "Feature", "geometry": {"type": "Point", "coordinates": [-123.2, 45.2 + dlat_m * M]},
            "properties": p}


def test_close_and_agreeing_cameras_merge_osm_wins():
    osm = cam("osm:node/1", "osm", 0, [10], brand="Flock Safety")
    gk = cam("gk:a", "ghostkit", 15, [35], confidence=0.8, verified=True, operator="PD")
    [m] = c.merge([osm], [gk])
    p = m["properties"]
    assert p["id"] == "osm:node/1" and p["source"] == "osm"
    assert m["geometry"]["coordinates"] == osm["geometry"]["coordinates"]
    assert p["directions"] == [10, 35]
    assert p["merged_ids"] == ["osm:node/1", "gk:a"]
    assert p["verified"] is True
    assert p["brand"] == "Flock Safety" and p["operator"] == "PD"
    assert "confidence" not in p  # max(1.0, 0.8) = the OSM default


def test_too_far_does_not_merge():
    assert len(c.merge([cam("osm:node/1", "osm", 0, [10])], [cam("gk:a", "ghostkit", 25, [10])])) == 2


def test_directions_disagree_does_not_merge():
    assert len(c.merge([cam("osm:node/1", "osm", 0, [0])], [cam("gk:a", "ghostkit", 5, [90])])) == 2


def test_unknown_direction_merges():
    [m] = c.merge([cam("osm:node/1", "osm", 0)], [cam("gk:a", "ghostkit", 5, [90])])
    assert m["properties"]["directions"] == [90]


def test_two_osm_cameras_never_merge():
    assert len(c.merge([cam("osm:node/1", "osm", 0, [0]), cam("osm:node/2", "osm", 2, [0])])) == 2


def test_ghostkit_and_user_merge_confidence_max():
    [m] = c.merge([cam("gk:a", "ghostkit", 0, [0], confidence=0.6)], [cam("user:u", "user", 3, [20])])
    assert m["properties"]["id"] == "gk:a"
    assert m["properties"]["confidence"] == 1.0
    assert m["properties"]["merged_ids"] == ["gk:a", "user:u"]


def test_picks_nearest_osm_and_absorbs_one_per_source():
    o1, o2 = cam("osm:node/1", "osm", 0), cam("osm:node/2", "osm", 18)
    g1, g2 = cam("gk:a", "ghostkit", 15), cam("gk:b", "ghostkit", 1)
    out = {f["properties"]["id"]: f for f in c.merge([o1, o2], [g1, g2])}
    assert set(out) == {"osm:node/1", "osm:node/2"}
    assert out["osm:node/2"]["properties"]["merged_ids"] == ["osm:node/2", "gk:a"]
    assert out["osm:node/1"]["properties"]["merged_ids"] == ["osm:node/1", "gk:b"]


def test_region_filter():
    inside = cam("osm:node/1", "osm")
    outside = {**cam("osm:node/2", "osm"), "geometry": {"type": "Point", "coordinates": [0, 0]}}
    out = c.region_cameras([inside, outside], [], [-124, 45, -123, 46])
    assert [f["properties"]["id"] for f in out] == ["osm:node/1"]

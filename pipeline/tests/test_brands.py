from blindspot_pipeline import cameras as c


def test_one_name_per_maker():
    assert c.canonical_brand("Flock") == "Flock Safety"
    assert c.canonical_brand(" flock  safety ") == "Flock Safety"
    assert c.canonical_brand("Live View Technologies") == "LiveView Technologies"
    assert c.canonical_brand("Neology, Inc.") == "Neology"
    assert c.canonical_brand("Leonardo") == "Leonardo"


def test_values_naming_no_maker():
    for v in (None, "", "I", "Unknown", "unknown", "?"):
        assert c.canonical_brand(v) is None


def test_applied_to_osm_and_deflock():
    f = c.from_osm("node", 1, {"man_made": "surveillance", "surveillance:type": "ALPR", "brand": "Flock"}, -122.0, 45.0)
    assert f["properties"]["brand"] == "Flock Safety"
    g = c.from_deflock({"geometry": {"coordinates": [-122.0, 45.0]}, "properties": {"osmId": 2, "osmType": "node", "brand": "Unknown"}})
    assert "brand" not in g["properties"]

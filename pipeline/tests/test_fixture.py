"""The committed McMinnville fixture pack verifies like the app would verify it."""
import gzip
import json
import os
import sqlite3
import tarfile

import pytest

from blindspot_pipeline import cameras, manifest, signing

HERE = os.path.dirname(os.path.abspath(__file__))
PACK = os.path.join(HERE, "..", "fixtures", "mcminnville")
PUB = os.path.join(HERE, "..", "keys", "pack-key.pub")

pytestmark = pytest.mark.skipif(not os.path.exists(os.path.join(PACK, "manifest.json")),
                                reason="fixture pack not built")


def test_signature_and_hashes():
    m = manifest.verify_pack(PACK, signing.load_public(PUB))
    assert m["region"] == "mcminnville"
    assert sum(f["size"] for f in m["files"].values()) < 30 * 1024 * 1024


def test_contents():
    with tarfile.open(os.path.join(PACK, "valhalla.tar")) as tf:
        names = tf.getnames()
    assert any(n.startswith("2/") and n.endswith(".gph") for n in names)
    doc = json.loads(gzip.decompress(open(os.path.join(PACK, "cameras.geojson.gz"), "rb").read()))
    assert doc["schema"] == cameras.SCHEMA and doc["region"] == "mcminnville"
    for f in doc["features"]:
        assert cameras.normalise_feed_feature(f) is not None
    db = sqlite3.connect(os.path.join(PACK, "search.sqlite"))
    assert db.execute("SELECT count(*) FROM place_fts WHERE place_fts MATCH 'mcminnville'").fetchone()[0] > 0
    with open(os.path.join(PACK, "basemap.pmtiles"), "rb") as fh:
        assert fh.read(7) == b"PMTiles"

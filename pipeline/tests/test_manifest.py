import json
import os

import pytest

from blindspot_pipeline import manifest, signing

HERE = os.path.dirname(os.path.abspath(__file__))
PUB = os.path.join(HERE, "..", "keys", "pack-key.pub")


def make_pack(d):
    for i, f in enumerate(manifest.PACK_FILES):
        (d / f).write_bytes(bytes([i]) * (100 + i))


@pytest.fixture
def key(tmp_path):
    return signing.generate(str(tmp_path / "k" / "pack-signing.key"))


def test_key_file_is_private_and_not_overwritten(tmp_path, key):
    p = tmp_path / "k" / "pack-signing.key"
    assert (os.stat(p).st_mode & 0o777) == 0o600
    with pytest.raises(FileExistsError):
        signing.generate(str(p))
    assert signing.public_b64(signing.load_private(str(p))) == signing.public_b64(key)


def test_sign_and_verify_pack(tmp_path, key):
    d = tmp_path / "oregon"
    d.mkdir()
    make_pack(d)
    m = manifest.build_manifest(str(d), "oregon", "Oregon", "2026-12-01", "2026-11-30T21:00:00Z",
                                [-124.6, 41.9, -116.4, 46.3], "2026-12-01", 3)
    manifest.write_signed(str(d), m, key)
    pub = signing.load_public(signing.public_b64(key))
    got = manifest.verify_pack(str(d), pub)
    assert got["files"]["search.sqlite"]["size"] == 102
    assert set(got) == {"schema", "region", "name", "build", "osm_timestamp", "bbox", "valhalla_build",
                        "cameras", "files"}

    # Any byte change to the manifest breaks the signature.
    raw = (d / "manifest.json").read_bytes()
    (d / "manifest.json").write_bytes(raw.replace(b'"cameras": 3', b'"cameras": 4'))
    with pytest.raises(ValueError, match="signature"):
        manifest.verify_pack(str(d), pub)
    (d / "manifest.json").write_bytes(raw)

    # A changed file fails the sha256 check.
    (d / "basemap.pmtiles").write_bytes(b"\x07" * 101)
    with pytest.raises(ValueError, match="mismatch"):
        manifest.verify_pack(str(d), pub)

    # Another key fails.
    other = signing.generate(str(tmp_path / "o" / "k"))
    with pytest.raises(ValueError):
        manifest.verify_pack(str(d), other.public_key(), check_files=False)


def test_index(tmp_path, key):
    for r in ("oregon", "washington"):
        d = tmp_path / r
        d.mkdir()
        make_pack(d)
        manifest.write_signed(str(d), manifest.build_manifest(
            str(d), r, r.title(), "2026-12-01", "", [0, 0, 1, 1], "2026-12-01", 5), key)
    (tmp_path / "us").mkdir()
    idx = manifest.build_index(str(tmp_path))
    assert idx["schema"] == "blindspot-index/1" and idx["build"] == "2026-12-01"
    assert [r["id"] for r in idx["regions"]] == ["oregon", "washington"]
    assert idx["regions"][0]["size"] == sum(100 + i for i in range(4))
    assert idx["regions"][0]["cameras"] == 5


def test_pinned_public_key_is_raw_ed25519():
    signing.load_public(PUB)  # 32 raw bytes, base64

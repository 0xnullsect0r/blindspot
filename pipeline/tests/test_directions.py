import pytest

from blindspot_pipeline.cameras import angle_diff, parse_directions


@pytest.mark.parametrize("raw,expected", [
    ("0;180", [0, 180]),
    ("NE", [45]),
    ("ne", [45]),
    ("45-135", [90]),
    ("338-23", [0.5]),          # clockwise sector across north
    ("NW-NE", [0]),
    ("90, 270", [90, 270]),
    ("SSW", [202.5]),
    ("NB", [0]),
    ("southwest", [225]),
    ("370", [10]),
    ("-90", [270]),
    ("360", [0]),
    ("12.25", [12.2]),
    ("0;0", [0]),
    ("", []),
    ("forward", []),
    (None, []),
    (135, [135]),
    ([10, "E"], [10, 90]),
])
def test_parse_directions(raw, expected):
    assert parse_directions(raw) == expected


def test_angle_diff_wraps():
    assert angle_diff(350, 10) == 20
    assert angle_diff(0, 180) == 180

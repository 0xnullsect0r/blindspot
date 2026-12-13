"""US regions: Geofabrik slug -> (name, USPS code, FIPS)."""
from __future__ import annotations

GEOFABRIK_US = "https://download.geofabrik.de/north-america/us"

STATES = {
    "alabama": ("Alabama", "AL", "01"), "alaska": ("Alaska", "AK", "02"),
    "arizona": ("Arizona", "AZ", "04"), "arkansas": ("Arkansas", "AR", "05"),
    "california": ("California", "CA", "06"), "colorado": ("Colorado", "CO", "08"),
    "connecticut": ("Connecticut", "CT", "09"), "delaware": ("Delaware", "DE", "10"),
    "district-of-columbia": ("District of Columbia", "DC", "11"), "florida": ("Florida", "FL", "12"),
    "georgia": ("Georgia", "GA", "13"), "hawaii": ("Hawaii", "HI", "15"),
    "idaho": ("Idaho", "ID", "16"), "illinois": ("Illinois", "IL", "17"),
    "indiana": ("Indiana", "IN", "18"), "iowa": ("Iowa", "IA", "19"),
    "kansas": ("Kansas", "KS", "20"), "kentucky": ("Kentucky", "KY", "21"),
    "louisiana": ("Louisiana", "LA", "22"), "maine": ("Maine", "ME", "23"),
    "maryland": ("Maryland", "MD", "24"), "massachusetts": ("Massachusetts", "MA", "25"),
    "michigan": ("Michigan", "MI", "26"), "minnesota": ("Minnesota", "MN", "27"),
    "mississippi": ("Mississippi", "MS", "28"), "missouri": ("Missouri", "MO", "29"),
    "montana": ("Montana", "MT", "30"), "nebraska": ("Nebraska", "NE", "31"),
    "nevada": ("Nevada", "NV", "32"), "new-hampshire": ("New Hampshire", "NH", "33"),
    "new-jersey": ("New Jersey", "NJ", "34"), "new-mexico": ("New Mexico", "NM", "35"),
    "new-york": ("New York", "NY", "36"), "north-carolina": ("North Carolina", "NC", "37"),
    "north-dakota": ("North Dakota", "ND", "38"), "ohio": ("Ohio", "OH", "39"),
    "oklahoma": ("Oklahoma", "OK", "40"), "oregon": ("Oregon", "OR", "41"),
    "pennsylvania": ("Pennsylvania", "PA", "42"), "rhode-island": ("Rhode Island", "RI", "44"),
    "south-carolina": ("South Carolina", "SC", "45"), "south-dakota": ("South Dakota", "SD", "46"),
    "tennessee": ("Tennessee", "TN", "47"), "texas": ("Texas", "TX", "48"),
    "utah": ("Utah", "UT", "49"), "vermont": ("Vermont", "VT", "50"),
    "virginia": ("Virginia", "VA", "51"), "washington": ("Washington", "WA", "53"),
    "west-virginia": ("West Virginia", "WV", "54"), "wisconsin": ("Wisconsin", "WI", "55"),
    "wyoming": ("Wyoming", "WY", "56"), "puerto-rico": ("Puerto Rico", "PR", "72"),
}

FIPS_TO_USPS = {v[2]: v[1] for v in STATES.values()}
FIPS_TO_USPS.update({"60": "AS", "66": "GU", "69": "MP", "78": "VI"})


def pbf_url(slug: str) -> str:
    return f"{GEOFABRIK_US}/{slug}-latest.osm.pbf"


def poly_url(slug: str) -> str:
    return f"{GEOFABRIK_US}/{slug}.poly"


def poly_bbox(text: str):
    """[w, s, e, n] of an Osmosis .poly file (ignores holes, starting with '!')."""
    xs, ys, hole = [], [], False
    for line in text.splitlines()[1:]:
        t = line.strip()
        if not t:
            continue
        if t == "END":
            hole = False
            continue
        parts = t.split()
        if len(parts) == 2:
            try:
                x, y = float(parts[0]), float(parts[1])
            except ValueError:
                continue
            if not hole:
                xs.append(x)
                ys.append(y)
        else:
            hole = t.startswith("!")
    return [min(xs), min(ys), max(xs), max(ys)]

import sqlite3

from blindspot_pipeline import regions, zipdb

GAZ = "GEOID\tALAND\tAWATER\tALAND_SQMI\tAWATER_SQMI\tINTPTLAT\tINTPTLONG                                                                                                               \n" \
      "97128\t1\t0\t0\t0\t45.210\t-123.198\n99362\t1\t0\t0\t0\t46.08\t-118.36\n"
REL = ("OID_ZCTA5_20|GEOID_ZCTA5_20|NAMELSAD_ZCTA5_20|AREALAND_ZCTA5_20|AREAWATER_ZCTA5_20|MTFCC_ZCTA5_20|"
       "CLASSFP_ZCTA5_20|FUNCSTAT_ZCTA5_20|OID_COUNTY_20|GEOID_COUNTY_20|NAMELSAD_COUNTY_20|AREALAND_COUNTY_20|"
       "AREAWATER_COUNTY_20|MTFCC_COUNTY_20|CLASSFP_COUNTY_20|FUNCSTAT_COUNTY_20|AREALAND_PART|AREAWATER_PART\n"
       "1|97128|ZCTA5 97128|1|0|G6350|B5|S|1|41071|Yamhill County|1|0|G4020|H1|A|500|0\n"
       "1|99362|ZCTA5 99362|1|0|G6350|B5|S|1|53071|Walla Walla County|1|0|G4020|H1|A|900|0\n"
       "1|99362|ZCTA5 99362|1|0|G6350|B5|S|1|41059|Umatilla County|1|0|G4020|H1|A|100|0\n"
       "|||||||||41001|Baker County|1|0|G4020|H1|A|100|0\n")


def test_zip_table(tmp_path):
    states = zipdb.parse_relationship(REL)
    assert states == {"97128": "OR", "99362": "WA"}
    out = tmp_path / "us" / "zip.sqlite"
    assert zipdb.write(str(out), zipdb.parse_gazetteer(GAZ), states) == 2
    db = sqlite3.connect(out)
    assert db.execute("SELECT * FROM zip WHERE zip='97128'").fetchone() == ("97128", 45.21, -123.198, "OR")


def test_poly_bbox():
    poly = "oregon\n1\n   -124.5 42.0\n   -116.5 42.0\n   -116.5 46.2\nEND\n!2\n  -200 0\nEND\nEND\n"
    assert regions.poly_bbox(poly) == [-124.5, 42.0, -116.5, 46.2]
    assert regions.STATES["oregon"] == ("Oregon", "OR", "41")


def test_gazetteer_pipe_format():
    text = "GEOID|GEOIDFQ|ALAND|AWATER|ALAND_SQMI|AWATER_SQMI|INTPTLAT|INTPTLONG\n00601|x|1|2|3|4|18.180555|-66.749961\n"
    assert list(zipdb.parse_gazetteer(text)) == [("00601", 18.180555, -66.749961)]

package dev.nullsect0r.blindspot.osm

import org.junit.Test
import kotlin.test.assertEquals

/** Reading a node back from the OSM API before a fix/delete (found on the dev server, 2026-12-27). */
class OsmNodeXmlTest {
    // As master.apis.dev.openstreetmap.org returned node 4365934440 (attribute values are XML-escaped).
    private val xml = """<?xml version="1.0" encoding="UTF-8"?>
<osm version="0.6" generator="OpenStreetMap server" copyright="OpenStreetMap and contributors">
 <node id="4365934440" visible="true" version="1" changeset="760014" timestamp="2026-12-28T03:59:51Z" user="blindspot-dev-test" uid="1" lat="45.5200000" lon="-122.6800000">
  <tag k="man_made" v="surveillance"/>
  <tag k="operator" v="Smith &amp; Jones PD"/>
  <tag k="note" v="&quot;north&quot; &lt;lane&gt; &#39;b&#39; &#x2192;"/>
 </node>
</osm>"""

    @Test fun readsVersionAndPositionFromTheNodeNotTheEnvelope() {
        val n = Osm.parseNode(xml)
        assertEquals("1", n.version) // not the <osm version="0.6"> or the <?xml version="1.0"?>
        assertEquals("45.5200000", n.lat)
        assertEquals("-122.6800000", n.lon)
    }

    /** A fix merges these with the new tags and re-escapes them: they must be decoded, or "&" becomes "&amp;" on the map. */
    @Test fun decodesTagEntities() {
        val t = Osm.parseNode(xml).tags
        assertEquals("Smith & Jones PD", t["operator"])
        assertEquals("\"north\" <lane> 'b' →", t["note"])
        assertEquals("surveillance", t["man_made"])
    }
}

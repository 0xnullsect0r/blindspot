package dev.nullsect0r.blindspot.ui.map

import dev.nullsect0r.blindspot.data.MapStyle
import dev.nullsect0r.blindspot.ui.theme.MapPalette
import dev.nullsect0r.blindspot.ui.theme.MapPalette.P
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Blindspot's own Protomaps basemap flavours (PLAN §8), built from the brand tokens: Dark
 * (default), Night (dimmer) and Sunlight (lighter roads, more contrast for glare; still the house
 * ground). One PMTiles source per installed pack; labels from bundled Noto glyphs (offline).
 */
object MapStyles {
    fun build(style: MapStyle, pmtiles: List<File>): String {
        val p = MapPalette.of(style)
        val root = JSONObject()
        root.put("version", 8)
        root.put("name", "Blindspot ${style.name.lowercase()}")
        root.put("glyphs", "asset://glyphs/{fontstack}/{range}.pbf")
        val sources = JSONObject()
        pmtiles.forEachIndexed { i, f ->
            sources.put("pm$i", JSONObject().put("type", "vector").put("url", "pmtiles://file://${f.absolutePath}")
                .put("attribution", "© OpenStreetMap contributors · Protomaps"))
        }
        root.put("sources", sources)
        val layers = JSONArray()
        layers.put(JSONObject().put("id", "bg").put("type", "background").put("paint", JSONObject().put("background-color", p.ground)))
        pmtiles.indices.forEach { i -> addLayers(layers, "pm$i", p, i) }
        root.put("layers", layers)
        return root.toString()
    }

    private fun j(s: String) = JSONArray(s)

    private fun addLayers(L: JSONArray, src: String, p: P, i: Int) {
        fun layer(id: String, type: String, srcLayer: String, filter: String?, paint: JSONObject, layout: JSONObject? = null, minzoom: Double? = null) {
            val o = JSONObject().put("id", "$id-$i").put("type", type).put("source", src).put("source-layer", srcLayer).put("paint", paint)
            if (filter != null) o.put("filter", j(filter))
            if (layout != null) o.put("layout", layout)
            if (minzoom != null) o.put("minzoom", minzoom)
            L.put(o)
        }
        layer("earth", "fill", "earth", null, JSONObject().put("fill-color", p.ground))
        layer("urban", "fill", "landuse", """["in",["get","kind"],["literal",["residential","commercial","industrial","retail","neighbourhood","school","hospital"]]]""", JSONObject().put("fill-color", p.urban))
        layer("park", "fill", "landuse", """["in",["get","kind"],["literal",["park","forest","wood","nature_reserve","grass","golf_course","cemetery","national_park","protected_area","meadow","farmland"]]]""", JSONObject().put("fill-color", p.park))
        layer("landcover", "fill", "landcover", """["in",["get","kind"],["literal",["forest","grassland","farmland","scrub"]]]""", JSONObject().put("fill-color", p.park).put("fill-opacity", 0.6))
        layer("water", "fill", "water", null, JSONObject().put("fill-color", p.water))
        layer("waterway", "line", "water", """["==",["geometry-type"],"LineString"]""", JSONObject().put("line-color", p.water).put("line-width", 1.2))
        layer("buildings", "fill", "buildings", null, JSONObject().put("fill-color", p.building), minzoom = 14.0)
        layer("boundaries", "line", "boundaries", """["<=",["get","kind_detail"],4]""", JSONObject().put("line-color", p.boundary).put("line-width", 1).put("line-dasharray", j("[3,2]")))
        layer("rail", "line", "roads", """["==",["get","kind"],"rail"]""", JSONObject().put("line-color", p.rail).put("line-width", 1).put("line-dasharray", j("[2,2]")), minzoom = 12.0)
        val w = { base: Double -> j("""["interpolate",["exponential",1.6],["zoom"],6,${base * 0.15},10,${base * 0.6},14,${base * 2.2},18,${base * 14}]""") }
        layer("road-minor", "line", "roads", """["in",["get","kind"],["literal",["minor_road","other","path"]]]""", JSONObject().put("line-color", p.minor).put("line-width", w(1.0)), JSONObject().put("line-cap", "butt").put("line-join", "round"), 12.0)
        layer("road-medium", "line", "roads", """["==",["get","kind"],"medium_road"]""", JSONObject().put("line-color", p.medium).put("line-width", w(1.3)), JSONObject().put("line-join", "round"), 9.0)
        layer("road-major", "line", "roads", """["==",["get","kind"],"major_road"]""", JSONObject().put("line-color", p.major).put("line-width", w(1.7)), JSONObject().put("line-join", "round"), 6.0)
        layer("road-highway", "line", "roads", """["==",["get","kind"],"highway"]""", JSONObject().put("line-color", p.highway).put("line-width", w(2.2)), JSONObject().put("line-join", "round"), 4.0)
        layer("water-label", "symbol", "water", """["has","name"]""",
            JSONObject().put("text-color", p.label).put("text-halo-color", p.halo).put("text-halo-width", 1.2),
            JSONObject().put("text-field", j("""["get","name"]""")).put("text-font", j("""["Noto Sans Italic"]""")).put("text-size", 12), 10.0)
        layer("road-label", "symbol", "roads", """["has","name"]""",
            JSONObject().put("text-color", p.label).put("text-halo-color", p.halo).put("text-halo-width", 1.5),
            JSONObject().put("symbol-placement", "line").put("text-field", j("""["get","name"]""")).put("text-font", j("""["Noto Sans Regular"]"""))
                .put("text-size", j("""["interpolate",["linear"],["zoom"],13,11,17,14]""")).put("text-max-angle", 30), 13.0)
        layer("place-label", "symbol", "places", """["in",["get","kind"],["literal",["locality","neighbourhood","macrohood"]]]""",
            JSONObject().put("text-color", p.labelMajor).put("text-halo-color", p.halo).put("text-halo-width", 1.6),
            JSONObject().put("text-field", j("""["get","name"]""")).put("text-font", j("""["Noto Sans Medium"]"""))
                .put("text-size", j("""["interpolate",["linear"],["zoom"],6,11,12,15,16,17]""")).put("text-transform", "uppercase").put("text-letter-spacing", 0.08))
        layer("region-label", "symbol", "places", """["==",["get","kind"],"region"]""",
            JSONObject().put("text-color", p.label).put("text-halo-color", p.halo).put("text-halo-width", 1.6),
            JSONObject().put("text-field", j("""["get","name"]""")).put("text-font", j("""["Noto Sans Medium"]""")).put("text-size", 13).put("text-transform", "uppercase").put("text-letter-spacing", 0.12))
    }

    /** No pack yet: just the ground, so overlays (region outlines, cameras) still draw. */
    fun empty(style: MapStyle): String = JSONObject().put("version", 8).put("glyphs", "asset://glyphs/{fontstack}/{range}.pbf").put("sources", JSONObject())
        .put("layers", JSONArray().put(JSONObject().put("id", "bg").put("type", "background").put("paint", JSONObject().put("background-color", MapPalette.of(style).ground)))).toString()
}

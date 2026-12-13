package dev.nullsect0r.blindspot.ui.theme

import androidx.compose.ui.graphics.toArgb
import dev.nullsect0r.blindspot.data.MapStyle

/** Map-only shades between the brand neutrals (roads, water, parks), per map style (PLAN §8). */
object MapPalette {
    data class P(
        val ground: String, val water: String, val park: String, val urban: String, val building: String,
        val minor: String, val medium: String, val major: String, val highway: String, val casing: String,
        val label: String, val labelMajor: String, val halo: String, val boundary: String, val rail: String,
    )

    fun hex(c: androidx.compose.ui.graphics.Color): String = "#%06X".format(c.toArgb() and 0xFFFFFF)

    fun of(s: MapStyle): P {
        val t = Tokens
        return when (s) {
            MapStyle.DARK -> P(hex(t.ink), "#0E1A1C", "#0F150E", hex(t.ink2), hex(t.ink3), "#2A2E26", "#3A3E34", "#545848", "#6E6A58", hex(t.ink), hex(t.label), hex(t.paper), hex(t.ink), hex(t.lineStrong), "#33362E")
            MapStyle.NIGHT -> P("#040504", "#081012", "#080C08", "#070907", "#0B0D0A", "#1C1F1A", "#262922", "#34372D", "#45433A", "#040504", "#6A6856", "#8C8972", "#040504", "#3A3D35", "#202219")
            MapStyle.SUNLIGHT -> P(hex(t.ink2), "#163036", "#18241A", hex(t.ink3), "#1F241D", "#5A5E52", "#7A7C6C", hex(t.paper), hex(t.bone), hex(t.ink), hex(t.paper), hex(t.bone), hex(t.ink), hex(t.lineStrong), "#5F6357")
        }
    }

}

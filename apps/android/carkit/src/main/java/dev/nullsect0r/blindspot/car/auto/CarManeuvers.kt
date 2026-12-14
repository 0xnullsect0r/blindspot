package dev.nullsect0r.blindspot.car.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.graphics.drawable.IconCompat
import dev.nullsect0r.blindspot.core.avoid.Step
import dev.nullsect0r.blindspot.ui.nav.maneuverIcon
import dev.nullsect0r.blindspot.core.avoid.Lane as RouteLane

/**
 * The route's maneuvers (OSRM type + modifier, as the engine gives them) in Android Auto's terms, with the
 * same icons as the phone's banner. The car draws the turn card from these on its main screen and cluster.
 */
object CarManeuvers {
    fun maneuver(s: Step): Maneuver {
        val left = s.modifier?.contains("left") == true
        val right = s.modifier?.contains("right") == true
        val type = when (s.type) {
            "depart" -> Maneuver.TYPE_DEPART
            "arrive" -> when { left -> Maneuver.TYPE_DESTINATION_LEFT; right -> Maneuver.TYPE_DESTINATION_RIGHT; else -> Maneuver.TYPE_DESTINATION }
            "roundabout", "rotary" -> if (s.exit != null) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW else Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
            "exit roundabout", "exit rotary" -> Maneuver.TYPE_ROUNDABOUT_EXIT_CCW
            "fork" -> if (left) Maneuver.TYPE_FORK_LEFT else Maneuver.TYPE_FORK_RIGHT
            "merge" -> when { left -> Maneuver.TYPE_MERGE_LEFT; right -> Maneuver.TYPE_MERGE_RIGHT; else -> Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED }
            "on ramp" -> when (s.modifier) {
                "slight left" -> Maneuver.TYPE_ON_RAMP_SLIGHT_LEFT; "sharp left" -> Maneuver.TYPE_ON_RAMP_SHARP_LEFT; "left" -> Maneuver.TYPE_ON_RAMP_NORMAL_LEFT
                "slight right" -> Maneuver.TYPE_ON_RAMP_SLIGHT_RIGHT; "sharp right" -> Maneuver.TYPE_ON_RAMP_SHARP_RIGHT; "right" -> Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT
                else -> Maneuver.TYPE_STRAIGHT
            }
            "off ramp" -> when (s.modifier) {
                "slight left" -> Maneuver.TYPE_OFF_RAMP_SLIGHT_LEFT; "left", "sharp left" -> Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT
                "slight right" -> Maneuver.TYPE_OFF_RAMP_SLIGHT_RIGHT; "right", "sharp right" -> Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT
                else -> Maneuver.TYPE_STRAIGHT
            }
            "new name" -> if (s.modifier == null || s.modifier == "straight") Maneuver.TYPE_NAME_CHANGE else turn(s.modifier)
            else -> turn(s.modifier) // turn, end of road, continue, notification, use lane
        }
        val b = Maneuver.Builder(type).setIcon(icon(maneuverIcon(s)))
        if (type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW) b.setRoundaboutExitNumber(s.exit!!.coerceIn(1, 1000))
        return b.build()
    }

    private fun turn(m: String?) = when (m) {
        "uturn" -> Maneuver.TYPE_U_TURN_LEFT // driving on the right
        "sharp right" -> Maneuver.TYPE_TURN_SHARP_RIGHT
        "right" -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        "slight right" -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
        "slight left" -> Maneuver.TYPE_TURN_SLIGHT_LEFT
        "left" -> Maneuver.TYPE_TURN_NORMAL_LEFT
        "sharp left" -> Maneuver.TYPE_TURN_SHARP_LEFT
        else -> Maneuver.TYPE_STRAIGHT
    }

    /** Lanes for the car's lane guidance; the recommended ones marked. */
    fun lanes(l: List<RouteLane>): List<Lane> = l.map { lane ->
        val b = Lane.Builder()
        val dirs = lane.indications.ifEmpty { listOf("straight") }
        dirs.forEach { d -> b.addDirection(LaneDirection.create(laneShape(d), lane.valid)) }
        b.build()
    }

    private fun laneShape(d: String) = when (d) {
        "uturn" -> LaneDirection.SHAPE_U_TURN_LEFT
        "sharp left" -> LaneDirection.SHAPE_SHARP_LEFT
        "left" -> LaneDirection.SHAPE_NORMAL_LEFT
        "slight left" -> LaneDirection.SHAPE_SLIGHT_LEFT
        "slight right" -> LaneDirection.SHAPE_SLIGHT_RIGHT
        "right" -> LaneDirection.SHAPE_NORMAL_RIGHT
        "sharp right" -> LaneDirection.SHAPE_SHARP_RIGHT
        "straight" -> LaneDirection.SHAPE_STRAIGHT
        else -> LaneDirection.SHAPE_UNKNOWN
    }

    private val cache = HashMap<ImageVector, CarIcon>()

    /** A Compose icon drawn into a white bitmap the car can tint (the host colours maneuver icons). */
    fun icon(v: ImageVector, sizePx: Int = 128): CarIcon = cache.getOrPut(v) {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL }
        val m = Matrix().apply { setScale(sizePx / v.viewportWidth, sizePx / v.viewportHeight) }
        fun draw(g: VectorGroup) {
            for (n in g) when (n) {
                is VectorPath -> c.drawPath(n.pathData.toPath().asAndroidPath().apply { transform(m) }, paint)
                is VectorGroup -> draw(n)
            }
        }
        draw(v.root)
        CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build()
    }
}

package dev.nullsect0r.blindspot.car.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.car.app.model.CarIcon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Straight
import androidx.compose.material.icons.outlined.TurnLeft
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.material.icons.outlined.TurnSlightLeft
import androidx.compose.material.icons.outlined.TurnSlightRight
import androidx.compose.material.icons.outlined.UTurnLeft
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.graphics.drawable.IconCompat
import dev.nullsect0r.blindspot.core.avoid.Lane

/** The lanes as one picture (the car's fallback when it doesn't draw lanes itself): lanes to use white, others dim. */
object LaneImage {
    fun of(lanes: List<Lane>, laneW: Int = 64, h: Int = 64): CarIcon {
        val bmp = Bitmap.createBitmap((laneW * lanes.size).coerceAtLeast(1), h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        lanes.forEachIndexed { i, l ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (l.valid) android.graphics.Color.WHITE else 0x66FFFFFF }
            val v = vector(l.indications.firstOrNull { l.valid } ?: l.indications.firstOrNull() ?: "straight")
            val m = Matrix().apply { setScale(laneW / v.viewportWidth, h / v.viewportHeight); postTranslate((i * laneW).toFloat(), 0f) }
            fun draw(g: VectorGroup) {
                for (n in g) when (n) {
                    is VectorPath -> c.drawPath(n.pathData.toPath().asAndroidPath().apply { transform(m) }, paint)
                    is VectorGroup -> draw(n)
                }
            }
            draw(v.root)
        }
        return CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build()
    }

    private fun vector(d: String): ImageVector = when (d) {
        "uturn" -> Icons.Outlined.UTurnLeft
        "sharp left", "left" -> Icons.Outlined.TurnLeft
        "slight left" -> Icons.Outlined.TurnSlightLeft
        "slight right" -> Icons.Outlined.TurnSlightRight
        "sharp right", "right" -> Icons.Outlined.TurnRight
        else -> Icons.Outlined.Straight
    }
}

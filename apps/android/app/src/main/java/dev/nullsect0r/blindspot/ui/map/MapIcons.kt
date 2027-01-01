package dev.nullsect0r.blindspot.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import dev.nullsect0r.blindspot.ui.theme.Tokens

/** Map symbols drawn in code from the tokens: square, flat, never colour alone (each has a shape). */
object MapIcons {
    private fun paint(c: androidx.compose.ui.graphics.Color, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c.toArgb()
        if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke } else style = Paint.Style.FILL
    }

    /** A camera: danger square with an ink lens-and-body glyph. */
    fun camera(d: Float, user: Boolean = false): Bitmap {
        val s = (22 * d).toInt()
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), paint(Tokens.ink))
        c.drawRect(1.5f * d, 1.5f * d, s - 1.5f * d, s - 1.5f * d, paint(if (user) Tokens.paper else Tokens.danger))
        val ink = paint(Tokens.ink)
        // body
        c.drawRect(5 * d, 8 * d, 14 * d, 15 * d, ink)
        // lens wedge
        val p = Path().apply { moveTo(14 * d, 10 * d); lineTo(18 * d, 7.5f * d); lineTo(18 * d, 15.5f * d); lineTo(14 * d, 13 * d); close() }
        c.drawPath(p, ink)
        return b
    }

    /** The user: a bone arrow with an ink edge, pointing up (rotated by heading). */
    fun puck(d: Float): Bitmap {
        val s = (30 * d).toInt()
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Path().apply { moveTo(s / 2f, 2 * d); lineTo(s - 5 * d, s - 4 * d); lineTo(s / 2f, s - 9 * d); lineTo(5 * d, s - 4 * d); close() }
        c.drawPath(p, paint(Tokens.bone))
        c.drawPath(p, paint(Tokens.ink, 2.5f * d))
        return b
    }

    /** A stop marker: start is a hollow square, via a numbered square, destination a filled bone square. */
    fun stop(d: Float, kind: Char, label: String? = null): Bitmap {
        val s = (26 * d).toInt()
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), paint(Tokens.ink))
        val inner = RectF(2 * d, 2 * d, s - 2 * d, s - 2 * d)
        when (kind) {
            'S' -> { c.drawRect(inner, paint(Tokens.bone, 3 * d)) }
            'D' -> { c.drawRect(inner, paint(Tokens.bone)); c.drawRect(9 * d, 9 * d, s - 9 * d, s - 9 * d, paint(Tokens.ink)) }
            else -> {
                c.drawRect(inner, paint(Tokens.ink3)); c.drawRect(inner, paint(Tokens.bone, 1.5f * d))
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Tokens.bone.toArgb(); textSize = 13 * d; textAlign = Paint.Align.CENTER; isFakeBoldText = true; typeface = android.graphics.Typeface.MONOSPACE }
                c.drawText(label ?: "", s / 2f, s / 2f + 4.5f * d, tp)
            }
        }
        return b
    }

    /** A search result on the map: an accent square numbered as in the result list. */
    fun result(d: Float, label: String): Bitmap {
        val s = (22 * d).toInt()
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), paint(Tokens.ink))
        c.drawRect(1.5f * d, 1.5f * d, s - 1.5f * d, s - 1.5f * d, paint(Tokens.accent))
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Tokens.ink.toArgb(); textSize = 12 * d; textAlign = Paint.Align.CENTER; isFakeBoldText = true; typeface = android.graphics.Typeface.MONOSPACE }
        c.drawText(label, s / 2f, s / 2f + 4 * d, tp)
        return b
    }

    /** A pin for a picked or searched place. */
    fun pin(d: Float): Bitmap {
        val s = (24 * d).toInt()
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(s / 2f - 1.5f * d, s / 2f, s / 2f + 1.5f * d, s.toFloat(), paint(Tokens.bone))
        c.drawRect(s / 2f - 7 * d, 0f, s / 2f + 7 * d, 14 * d, paint(Tokens.bone))
        c.drawRect(s / 2f - 3 * d, 4 * d, s / 2f + 3 * d, 10 * d, paint(Tokens.ink))
        return b
    }
}

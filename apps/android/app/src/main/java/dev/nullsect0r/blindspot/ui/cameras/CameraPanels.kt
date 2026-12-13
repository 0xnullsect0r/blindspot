package dev.nullsect0r.blindspot.ui.cameras

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nullsect0r.blindspot.core.geo.Geo
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.share.Share
import dev.nullsect0r.blindspot.ui.theme.*
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

fun sourceName(s: CameraSource) = when (s) { CameraSource.OSM -> "OpenStreetMap / DeFlock"; CameraSource.GHOSTKIT -> "Ghost Kit"; CameraSource.USER -> "Your marks" }

/** Camera detail sheet (PLAN §10 #13): every field, every source, copy, OSM, navigate. */
@Composable
fun CameraDetail(c: Camera, units: Units, me: LatLon?, onClose: () -> Unit, onNavigateTo: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val osmId = c.ids.firstOrNull { it.startsWith("osm:") }?.removePrefix("osm:")
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Label("ALPR camera", color = Tokens.danger)
                Text(c.brand ?: "Unknown brand", style = Type.h2, color = Tokens.bone)
                me?.let { Text(Format.distance(Geo.distance(it, c.pos), units) + " away", style = Type.small, color = Tokens.paper) }
            }
            BsIconButton(Icons.Outlined.Close, "Close", onClose, filled = false)
        }
        Spacer(Modifier.height(12.dp))
        fun row(k: String, v: String?) = v?.takeIf { it.isNotBlank() }?.let { k to it }
        val rows = listOfNotNull(
            row("Operator", c.operator), row("Model", c.model),
            row("Facing", c.directions.takeIf { it.isNotEmpty() }?.joinToString(", ") { Format.direction(it) } ?: "Unknown (all directions)"),
            row("Zone", c.zone), row("Mount", c.mount), row("Reference", c.ref), row("Since", c.startDate),
            row("Last seen", c.lastSeen), row("Verified", if (c.verified) "In person" else null),
            row("Confidence", "${Math.round(c.confidence * 100)}%"),
            row("Sources", c.sources.joinToString(", ") { sourceName(it) }),
            row("Coordinates", Format.coords(c.lat, c.lon)),
        )
        rows.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Label(k, Modifier.width(110.dp))
                Text(v, style = if (k == "Coordinates") Type.num(14.sp, androidx.compose.ui.text.font.FontWeight.Normal) else Type.body, color = Tokens.bone)
            }
            Rule()
        }
        Spacer(Modifier.height(16.dp))
        BsButton("Navigate here", onNavigateTo, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, icon = Icons.Outlined.Directions)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BsButton("Copy", {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Coordinates", Format.coords(c.lat, c.lon)))
            }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.ContentCopy)
            BsButton("Share", { Share.camera(ctx, c) }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Share)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (osmId != null) BsButton("View on OSM", {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/$osmId")))
            }, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.OpenInNew)
            BsButton(if (osmId != null) "Fix on OSM" else "Submit to OSM", onEdit, Modifier.weight(1f), kind = ButtonKind.GHOST, icon = Icons.Outlined.Edit)
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Mark a camera here: tap the map to move it, set its direction on the dial (or leave it unknown). */
@Composable
fun MarkCameraPanel(mark: Pair<LatLon, Double?>, brands: List<String>, onDirection: (Double?) -> Unit, onSave: (Double?, String?) -> Unit, onCancel: () -> Unit) {
    var brand by remember { mutableStateOf("Flock Safety") }
    val dir = mark.second
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mark a camera", style = Type.h2, color = Tokens.bone, modifier = Modifier.weight(1f))
            BsIconButton(Icons.Outlined.Close, "Cancel", onCancel, filled = false)
        }
        Text("Tap the map to move it. Drag the dial to the way the camera faces.", style = Type.small, color = Tokens.paper)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DirectionDial(dir, onDirection, Modifier.size(148.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Label("Facing")
                Text(dir?.let { Format.direction(it) } ?: "Unknown", style = Type.num(22.sp), color = Tokens.bone)
                Spacer(Modifier.height(8.dp))
                if (dir != null) BsButton("Unknown", { onDirection(null) }, kind = ButtonKind.GHOST)
            }
        }
        Spacer(Modifier.height(12.dp))
        BsTextField(brand, { brand = it }, label = "Brand", placeholder = "Flock Safety")
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("Flock Safety", "Motorola Solutions") + brands).distinct().take(3).forEach { b -> Chip(b, onClick = { brand = b }) }
        }
        Spacer(Modifier.height(16.dp))
        BsButton("Save mark", { onSave(dir, brand) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
        Text("Marks stay on this phone. You can submit them to OpenStreetMap from Cameras → My marks.", style = Type.small, color = Tokens.label, modifier = Modifier.padding(vertical = 12.dp))
    }
}

/** A compass dial; drag or tap to set a bearing. TalkBack can adjust it in 15° steps. */
@Composable
fun DirectionDial(value: Double?, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    fun bearingAt(o: Offset, w: Float, h: Float) = Geo.norm360(Math.toDegrees(atan2((o.x - w / 2).toDouble(), -(o.y - h / 2).toDouble())))
    Canvas(
        modifier.border(1.dp, Tokens.lineStrong)
            .pointerInput(Unit) { detectTapGestures { onChange(Math.round(bearingAt(it, size.width.toFloat(), size.height.toFloat()) / 5) * 5.0) } }
            .pointerInput(Unit) { detectDragGestures { ch, _ -> onChange(Math.round(bearingAt(ch.position, size.width.toFloat(), size.height.toFloat()) / 5) * 5.0) } }
            .semantics {
                contentDescription = "Direction dial"
                progressBarRangeInfo = ProgressBarRangeInfo((value ?: 0.0).toFloat(), 0f..360f)
                setProgress { v -> onChange(Geo.norm360(Math.round(v / 15f) * 15.0)); true }
            },
    ) {
        val r = size.minDimension / 2 - 10
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Tokens.lineStrong, r, c, style = Stroke(1.dp.toPx()))
        for (k in 0 until 8) {
            val a = Math.toRadians(k * 45.0)
            val inner = if (k % 2 == 0) r - 10 else r - 5
            drawLine(Tokens.label, Offset(c.x + (sin(a) * inner).toFloat(), c.y - (cos(a) * inner).toFloat()), Offset(c.x + (sin(a) * r).toFloat(), c.y - (cos(a) * r).toFloat()), 1.5f)
        }
        if (value != null) {
            val a = Math.toRadians(value)
            val half = Math.toRadians(35.0)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x, c.y)
                lineTo(c.x + (sin(a - half) * r).toFloat(), c.y - (cos(a - half) * r).toFloat())
                lineTo(c.x + (sin(a + half) * r).toFloat(), c.y - (cos(a + half) * r).toFloat())
                close()
            }
            drawPath(path, Tokens.danger.copy(alpha = 0.35f))
            drawLine(Tokens.danger, c, Offset(c.x + (sin(a) * r).toFloat(), c.y - (cos(a) * r).toFloat()), 3.dp.toPx())
        }
        drawRect(Tokens.bone, topLeft = Offset(c.x - 5, c.y - 5), size = androidx.compose.ui.geometry.Size(10f, 10f))
    }
}


package dev.nullsect0r.blindspot.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.RouteOption
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.gpx.Gpx
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.share.RouteLink
import dev.nullsect0r.blindspot.data.AppSettings
import dev.nullsect0r.blindspot.ui.home.Stop
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Share sheet, GPX export, links and QR codes (PLAN §10 #45–47). Everything is built on the phone. */
object Share {
    val showQr = MutableStateFlow<String?>(null)

    fun routeLink(ctx: Context, stops: List<Stop>, option: OptionKind, s: AppSettings): String {
        val me = ctx.getString(R.string.home_my_location)
        return RouteLink(stops.mapNotNull { it.pos }, stops.map { it.name.takeIf { n -> n != me && n != "My location" } }, option, s.rangeFt, s.directional).toUri()
    }

    fun route(ctx: Context, stops: List<Stop>, option: OptionKind, s: AppSettings) {
        val link = routeLink(ctx, stops, option, s)
        val web = link.replace("blindspot://route", "https://blindspot.aricummings.com/r")
        text(ctx, ctx.getString(R.string.share_route_text, stops.lastOrNull()?.name ?: ctx.getString(R.string.share_destination), web), ctx.getString(R.string.share_route_chooser))
    }

    fun place(ctx: Context, name: String, p: LatLon) =
        text(ctx, "$name\ngeo:${"%.6f".format(Locale.ROOT, p.lat)},${"%.6f".format(Locale.ROOT, p.lon)}", ctx.getString(R.string.share_place_chooser))

    fun camera(ctx: Context, c: Camera) = text(ctx,
        "${c.brand ?: ctx.getString(R.string.share_alpr_camera)}${c.operator?.let { " " + ctx.getString(R.string.share_operated_by, it) } ?: ""}\n" +
            "geo:${"%.6f".format(Locale.ROOT, c.lat)},${"%.6f".format(Locale.ROOT, c.lon)}" +
            (c.ids.firstOrNull { it.startsWith("osm:") }?.let { "\nhttps://www.openstreetmap.org/${it.removePrefix("osm:")}" } ?: ""),
        ctx.getString(R.string.share_camera_chooser))

    private fun text(ctx: Context, t: String, title: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Writes the GPX and shares it (or opens it in OsmAnd / Organic Maps). */
    fun gpx(ctx: Context, name: String, o: RouteOption, stops: List<Stop>, openIn: Boolean) {
        val clean = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "route" }.take(40)
        val ts = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date())
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "blindspot-$clean-$ts.gpx")
        val first = stops.first().pos!!; val last = stops.last().pos!!
        f.writeText(Gpx.write(name, o.route, first, last, stops.first().name, stops.last().name))
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val i = if (openIn) Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/gpx+xml")
        else Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        i.clipData = ClipData.newRawUri(f.name, uri)
        // Blindspot opens GPX itself (import): never offer it as where to open its own export.
        if (openIn && ctx.packageManager.queryIntentActivities(i, 0).none { it.activityInfo.packageName != ctx.packageName }) {
            // No map app takes GPX: say which ones do, rather than an empty chooser (which showed nothing at all).
            android.widget.Toast.makeText(ctx, ctx.getString(R.string.share_open_in_none), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val chooser = Intent.createChooser(i, ctx.getString(if (openIn) R.string.share_open_in else R.string.share_gpx_chooser)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (openIn) chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, dev.nullsect0r.blindspot.MainActivity::class.java)))
        ctx.startActivity(chooser)
    }

    fun qr(text: String, size: Int = 720): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val ink = Tokens.ink.toArgb(); val paper = Tokens.qrPaper.toArgb()
        for (y in 0 until size) for (x in 0 until size) b.setPixel(x, y, if (m[x, y]) ink else paper)
        return b
    }
}

@Composable
fun QrDialog() {
    val text by Share.showQr.collectAsState()
    val t = text ?: return
    val bmp = remember(t) { Share.qr(t) }
    Dialog({ Share.showQr.value = null }) {
        Column(Modifier.background(Tokens.ink2).border(1.dp, Tokens.line).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(stringResource(R.string.share_qr_label))
            Spacer(Modifier.height(12.dp))
            val qrCd = stringResource(R.string.share_qr_cd)
            Image(bmp.asImageBitmap(), null, Modifier.size(260.dp).semantics { contentDescription = qrCd })
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.share_qr_note), style = Type.small, color = Tokens.paper)
            Spacer(Modifier.height(12.dp))
            BsButton(stringResource(R.string.common_done), { Share.showQr.value = null }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
        }
    }
}

@Composable
fun GpxDialog(default: String, onDismiss: () -> Unit, onExport: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf(default) }
    Dialog(onDismiss) {
        Column(Modifier.background(Tokens.ink2).border(1.dp, Tokens.line).padding(20.dp)) {
            Text(stringResource(R.string.share_gpx_title), style = Type.h3, color = Tokens.bone)
            Spacer(Modifier.height(12.dp))
            BsTextField(name, { name = it }, label = stringResource(R.string.share_gpx_name), placeholder = stringResource(R.string.share_gpx_name_hint))
            Spacer(Modifier.height(16.dp))
            BsButton(stringResource(R.string.share_gpx_share_file), { onExport(name.ifBlank { "route" }, false) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            BsButton(stringResource(R.string.share_gpx_open_in), { onExport(name.ifBlank { "route" }, true) }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            Spacer(Modifier.height(8.dp))
            BsButton(stringResource(R.string.common_cancel), onDismiss, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
        }
    }
}

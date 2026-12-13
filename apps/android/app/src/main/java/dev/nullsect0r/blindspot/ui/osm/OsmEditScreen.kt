package dev.nullsect0r.blindspot.ui.osm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.BuildConfig
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.data.OsmEdit
import dev.nullsect0r.blindspot.osm.Osm
import dev.nullsect0r.blindspot.osm.UploadWorker
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.cameras.DirectionDial
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Add, fix or delete a camera on OpenStreetMap. Queued if offline or signed out; uploaded later. */
@Composable
fun OsmEditScreen(id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val g = (ctx.applicationContext as App).graph
    val scope = rememberCoroutineScope()
    val set by g.cameras.set.collectAsStateWithLifecycle()
    val signedIn by Osm.signedIn.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { Osm.refreshState(ctx) }
    val cam = set.byId[id]
    val osmNode = cam?.ids?.firstOrNull { it.startsWith("osm:node/") }?.removePrefix("osm:node/")?.toLongOrNull()
    val userId = cam?.ids?.firstOrNull { it.startsWith("user:") }
    var brand by remember(cam) { mutableStateOf(cam?.brand ?: "") }
    var operator by remember(cam) { mutableStateOf(cam?.operator ?: "") }
    var dir by remember(cam) { mutableStateOf(cam?.directions?.firstOrNull()) }
    var done by remember { mutableStateOf<String?>(null) }
    val configured = BuildConfig.OSM_CLIENT_ID.isNotBlank()

    Screen(stringResource(if (osmNode != null) R.string.osm_title_fix else R.string.osm_title_submit), onBack) {
        if (cam == null) { StateView(Icons.Outlined.SearchOff, stringResource(R.string.osm_not_found_title), stringResource(R.string.osm_not_found_body)); return@Screen }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(Format.coords(cam.lat, cam.lon), style = Type.num(14.sp0()), color = Tokens.label)
            Spacer(Modifier.height(12.dp))
            BsTextField(brand, { brand = it }, label = stringResource(R.string.osm_brand), placeholder = "Flock Safety")
            Spacer(Modifier.height(12.dp))
            BsTextField(operator, { operator = it }, label = stringResource(R.string.osm_operator), placeholder = stringResource(R.string.osm_operator_hint))
            Spacer(Modifier.height(12.dp))
            Label(stringResource(R.string.osm_facing))
            Row { DirectionDial(dir, { dir = it }, Modifier.size(140.dp)); Spacer(Modifier.width(16.dp)); Text(dir?.let { Format.direction(it) } ?: stringResource(R.string.osm_direction_unknown), style = Type.h3, color = Tokens.bone) }
            Spacer(Modifier.height(16.dp))
            if (!configured) Banner(stringResource(R.string.osm_not_configured), Icons.Outlined.Info)
            else if (!signedIn) Banner(stringResource(R.string.osm_sign_in_banner), Icons.Outlined.Login, action = stringResource(R.string.osm_sign_in), onAction = { Osm.signIn(ctx) })
            Spacer(Modifier.height(12.dp))
            fun queue(kind: String) = scope.launch {
                val tags = Osm.tags(brand, operator, listOfNotNull(dir))
                g.db.cameras().queue(OsmEdit(kind = kind, userCameraId = userId, osmNodeId = osmNode, lat = cam.lat, lon = cam.lon,
                    tagsJson = JsonObject(tags.mapValues { JsonPrimitive(it.value) }).toString()))
                userId?.let { u -> g.db.cameras().userCamerasNow().firstOrNull { it.id == u }?.let { g.db.cameras().upsertUser(it.copy(osmState = "queued")) } }
                UploadWorker.run(ctx)
                done = res.getString(if (signedIn) R.string.osm_done_uploading else R.string.osm_done_queued)
            }
            BsButton(stringResource(if (osmNode != null) R.string.osm_submit_fix else R.string.osm_submit_camera), { queue(if (osmNode != null) "fix" else "add") }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Upload)
            if (osmNode != null) { Spacer(Modifier.height(8.dp)); BsButton(stringResource(R.string.osm_delete), { queue("delete") }, Modifier.fillMaxWidth(), kind = ButtonKind.DANGER) }
            done?.let { Spacer(Modifier.height(12.dp)); Banner(it, Icons.Outlined.CheckCircleOutline) }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.osm_tags_note), style = Type.small, color = Tokens.label)
            if (signedIn) BsButton(stringResource(R.string.osm_sign_out), { Osm.signOut(ctx) }, kind = ButtonKind.GHOST)
        }
    }
}

private fun Int.sp0() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

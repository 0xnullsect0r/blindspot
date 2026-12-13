package dev.nullsect0r.blindspot.ui.regions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.packs.Manifest
import dev.nullsect0r.blindspot.packs.PackWorker
import dev.nullsect0r.blindspot.packs.RegionInfo
import dev.nullsect0r.blindspot.packs.RegionList
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.home.suggestedRegion
import dev.nullsect0r.blindspot.ui.theme.*
import dev.nullsect0r.blindspot.util.rememberOnline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Regions: download, update, pause/resume and delete state packs (docs/spec/packs.md). */
@Composable
fun RegionsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val installed by g.packs.installed.collectAsStateWithLifecycle()
    val work by WorkManager.getInstance(ctx).getWorkInfosByTagFlow("pack").collectAsStateWithLifecycle(emptyList())
    val online = rememberOnline()
    val settings by g.settings.state.collectAsStateWithLifecycle()
    var remote by remember { mutableStateOf<RegionList?>(null) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(online, settings.packServer) {
        if (!online) return@LaunchedEffect
        remoteError = null
        remote = withContext(Dispatchers.IO) {
            runCatching { g.packs.json.decodeFromString<RegionList>(g.http.get(settings.packServer.trimEnd('/') + "/index.json").decodeToString()) }
                .onFailure { remoteError = "Couldn't reach the pack server." }.getOrNull()
        }
    }
    val published = remote?.regions?.associateBy { it.id } ?: emptyMap()
    val all = g.packs.bundledRegions.map { r -> published[r.id]?.let { p -> r.copy(size = p.size, cameras = p.cameras, build = p.build) } ?: r } +
        published.values.filter { p -> g.packs.bundledRegions.none { it.id == p.id } } // self-hosted or test regions
    val suggested = suggestedRegion()
    fun runningFor(id: String) = work.firstOrNull { PackWorker.tag(id) in it.tags && !it.state.isFinished }
    fun failedFor(id: String) = work.filter { PackWorker.tag(id) in it.tags && it.state == WorkInfo.State.FAILED }.maxByOrNull { it.outputData.keyValueMap.size }

    Screen("Regions", onBack) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("Each state is one download: roads for routing, the map, search and cameras. Everything then works offline.", style = Type.body, color = Tokens.paper)
                    Spacer(Modifier.height(8.dp))
                    Text("Used on this phone: ${PackWorker.mb(g.packs.usedBytes())} MB", style = Type.num(14.sp), color = Tokens.label)
                    if (!online) { Spacer(Modifier.height(8.dp)); Banner("Offline: installed regions still work. Downloads start when you're back online.", Icons.Outlined.CloudOff) }
                    remoteError?.let { Spacer(Modifier.height(8.dp)); Banner(it, Icons.Outlined.ErrorOutline, tone = Tokens.danger) }
                    if (g.packs.mixedBuilds()) { Spacer(Modifier.height(8.dp)); Banner("Regions are from different builds. Update all so routes cross state lines.", Icons.Outlined.Warning, action = "Update all", onAction = { installed.forEach { PackWorker.start(ctx, it.region) } }) }
                }
            }
            if (installed.isNotEmpty()) {
                item { LabelRule("Installed", Modifier.padding(horizontal = 16.dp)) }
                items(installed, key = { "i" + it.region }) { m ->
                    val pub = published[m.region]
                    InstalledRow(m, pub, runningFor(m.region), g.packs.status(m.region)?.cameras_updated,
                        onUpdate = { PackWorker.start(ctx, m.region, name = m.name) }, onDelete = { g.packs.delete(m.region); g.onPacksChanged() })
                }
            }
            item {
                LabelRule("All states", Modifier.padding(horizontal = 16.dp))
                BsTextField(filter, { filter = it }, Modifier.padding(horizontal = 16.dp), placeholder = "Filter states", leading = Icons.Outlined.FilterList)
                Spacer(Modifier.height(8.dp))
            }
            val list = all.filter { r -> installed.none { it.region == r.id } && (filter.isBlank() || r.name.contains(filter, true)) }
                .sortedWith(compareBy({ it.id != suggested }, { published[it.id] == null }, { it.name }))
            items(list, key = { it.id }) { r ->
                RegionRow(r, available = published.isEmpty() || published.containsKey(r.id), suggested = r.id == suggested, running = runningFor(r.id),
                    failed = failedFor(r.id)?.outputData?.getString(PackWorker.KEY_ERROR),
                    onDownload = { PackWorker.start(ctx, r.id, name = r.name) }, onPause = { PackWorker.pause(ctx, r.id) })
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun Progress(w: WorkInfo) {
    val done = w.progress.getLong(PackWorker.KEY_DONE, 0); val total = w.progress.getLong(PackWorker.KEY_TOTAL, 0)
    val file = w.progress.getString(PackWorker.KEY_FILE)
    val frac = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    Column(Modifier.semantics { contentDescription = "Downloading, ${(frac * 100).toInt()} percent" }) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Tokens.line)) { Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Tokens.accent)) }
        Spacer(Modifier.height(4.dp))
        Text(
            when (w.state) {
                WorkInfo.State.ENQUEUED -> "Waiting for a connection"
                else -> if (total > 0) "${PackWorker.mb(done)} of ${PackWorker.mb(total)} MB" + (file?.let { " · $it" } ?: "") else "Starting"
            },
            style = Type.num(13.sp, androidx.compose.ui.text.font.FontWeight.Normal), color = Tokens.paper,
        )
    }
}

@Composable
private fun RegionRow(r: RegionInfo, available: Boolean, suggested: Boolean, running: WorkInfo?, failed: String?, onDownload: () -> Unit, onPause: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name, style = Type.bodyStrong, color = if (available) Tokens.bone else Tokens.label)
                    if (suggested) { Spacer(Modifier.width(8.dp)); Chip("Suggested") }
                }
                Text(
                    if (!available) "Not published yet" else listOfNotNull(r.size?.let { "${PackWorker.mb(it)} MB" }, r.cameras?.let { "$it cameras" }, r.build?.let { "build $it" }).joinToString(" · ").ifBlank { "Size shown when online" },
                    style = Type.small, color = Tokens.label,
                )
            }
            when {
                running != null -> BsButton("Pause", onPause, kind = ButtonKind.SECONDARY)
                available -> BsButton(if (failed != null) "Retry" else "Download", onDownload, kind = ButtonKind.GHOST, icon = Icons.Outlined.Download)
            }
        }
        if (running != null) Progress(running)
        if (failed != null && running == null) Text(failed, style = Type.small, color = Tokens.danger)
        Rule()
    }
}

@Composable
private fun InstalledRow(m: Manifest, pub: RegionInfo?, running: WorkInfo?, camerasUpdated: String?, onUpdate: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val outdated = pub?.build != null && pub.build != m.build
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.name, style = Type.bodyStrong, color = Tokens.bone)
                Text("${PackWorker.mb(m.totalSize)} MB · ${m.cameras ?: 0} cameras · build ${m.build}", style = Type.small, color = Tokens.paper)
                camerasUpdated?.let { Text("Cameras refreshed $it", style = Type.small, color = Tokens.label) }
                if (outdated) Text("Update available (build ${pub!!.build})", style = Type.small, color = Tokens.accentBright)
            }
            if (running == null) {
                if (outdated) BsButton("Update", onUpdate, kind = ButtonKind.SECONDARY)
                BsIconButton(Icons.Outlined.DeleteOutline, "Delete ${m.name}", { confirm = true }, filled = false, tint = Tokens.paper)
            }
        }
        if (running != null) Progress(running)
        if (confirm) Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Delete ${m.name}?", style = Type.small, color = Tokens.bone, modifier = Modifier.weight(1f))
            BsButton("Delete", { confirm = false; onDelete() }, kind = ButtonKind.DANGER)
            BsButton("Keep", { confirm = false }, kind = ButtonKind.GHOST)
        }
        Rule()
    }
}

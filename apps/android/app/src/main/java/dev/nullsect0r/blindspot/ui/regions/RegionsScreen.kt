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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.R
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
    val res = androidx.compose.ui.platform.LocalResources.current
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
                .onFailure { remoteError = res.getString(R.string.regions_server_unreachable) }.getOrNull()
        }
    }
    val published = remote?.regions?.associateBy { it.id } ?: emptyMap()
    val all = g.packs.bundledRegions.map { r -> published[r.id]?.let { p -> r.copy(size = p.size, cameras = p.cameras, build = p.build) } ?: r } +
        published.values.filter { p -> g.packs.bundledRegions.none { it.id == p.id } } // self-hosted or test regions
    val suggested = suggestedRegion()
    fun runningFor(id: String) = work.firstOrNull { PackWorker.tag(id) in it.tags && !it.state.isFinished }
    fun failedFor(id: String) = work.filter { PackWorker.tag(id) in it.tags && it.state == WorkInfo.State.FAILED }.maxByOrNull { it.outputData.keyValueMap.size }

    Screen(stringResource(R.string.regions_title), onBack) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.regions_intro), style = Type.body, color = Tokens.paper)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.regions_used, PackWorker.mb(g.packs.usedBytes())), style = Type.num(14.sp), color = Tokens.label)
                    if (!online) { Spacer(Modifier.height(8.dp)); Banner(stringResource(R.string.regions_offline), Icons.Outlined.CloudOff) }
                    remoteError?.let { Spacer(Modifier.height(8.dp)); Banner(it, Icons.Outlined.ErrorOutline, tone = Tokens.danger) }
                    if (g.packs.mixedBuilds()) { Spacer(Modifier.height(8.dp)); Banner(stringResource(R.string.regions_mixed_builds), Icons.Outlined.Warning, action = stringResource(R.string.regions_update_all), onAction = { installed.forEach { PackWorker.start(ctx, it.region) } }) }
                }
            }
            if (installed.isNotEmpty()) {
                item { LabelRule(stringResource(R.string.regions_installed), Modifier.padding(horizontal = 16.dp)) }
                items(installed, key = { "i" + it.region }) { m ->
                    val pub = published[m.region]
                    InstalledRow(m, pub, runningFor(m.region), g.packs.status(m.region)?.cameras_updated,
                        onUpdate = { PackWorker.start(ctx, m.region, name = m.name) }, onDelete = { g.packs.delete(m.region); g.onPacksChanged() })
                }
            }
            item {
                LabelRule(stringResource(R.string.regions_all_states), Modifier.padding(horizontal = 16.dp))
                BsTextField(filter, { filter = it }, Modifier.padding(horizontal = 16.dp), placeholder = stringResource(R.string.regions_filter), leading = Icons.Outlined.FilterList)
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
    val cd = stringResource(R.string.regions_downloading_cd, (frac * 100).toInt())
    Column(Modifier.semantics { contentDescription = cd }) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Tokens.line)) { Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Tokens.accent)) }
        Spacer(Modifier.height(4.dp))
        Text(
            when (w.state) {
                WorkInfo.State.ENQUEUED -> stringResource(R.string.regions_waiting_connection)
                else -> if (total > 0) stringResource(R.string.regions_progress_mb, PackWorker.mb(done), PackWorker.mb(total)) + (file?.let { " · $it" } ?: "") else stringResource(R.string.regions_starting)
            },
            style = Type.num(13.sp, androidx.compose.ui.text.font.FontWeight.Normal), color = Tokens.paper,
        )
    }
}

@Composable
internal fun RegionRow(r: RegionInfo, available: Boolean, suggested: Boolean, running: WorkInfo?, failed: String?, onDownload: () -> Unit, onPause: () -> Unit) {
    val sizeWhenOnline = stringResource(R.string.regions_size_when_online)
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name, style = Type.bodyStrong, color = if (available) Tokens.bone else Tokens.label)
                    if (suggested) { Spacer(Modifier.width(8.dp)); Chip(stringResource(R.string.regions_suggested)) }
                }
                Text(
                    if (!available) stringResource(R.string.regions_not_published) else listOfNotNull(r.size?.let { stringResource(R.string.regions_size_mb, PackWorker.mb(it)) }, r.cameras?.let { pluralStringResource(R.plurals.regions_cameras, it, it) }, r.build?.let { stringResource(R.string.regions_build, it) }).joinToString(" · ").ifBlank { sizeWhenOnline },
                    style = Type.small, color = Tokens.label,
                )
            }
            when {
                running != null -> BsButton(stringResource(R.string.regions_pause), onPause, Modifier.spoken(stringResource(R.string.regions_pause_cd, r.name)), kind = ButtonKind.SECONDARY)
                available -> BsButton(
                    if (failed != null) stringResource(R.string.common_retry) else stringResource(R.string.common_download), onDownload,
                    Modifier.spoken(stringResource(if (failed != null) R.string.regions_retry_cd else R.string.regions_download_cd, r.name)),
                    kind = ButtonKind.GHOST, icon = Icons.Outlined.Download,
                )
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
                Text(stringResource(R.string.regions_size_mb, PackWorker.mb(m.totalSize)) + " · " + pluralStringResource(R.plurals.regions_cameras, m.cameras ?: 0, m.cameras ?: 0) + " · " + stringResource(R.string.regions_build, m.build), style = Type.small, color = Tokens.paper)
                camerasUpdated?.let { Text(stringResource(R.string.regions_cameras_refreshed, relativeTime(it)), style = Type.small, color = Tokens.label) }
                if (outdated) Text(stringResource(R.string.regions_update_available, pub!!.build!!), style = Type.small, color = Tokens.accentBright)
            }
            if (running == null) {
                if (outdated) BsButton(stringResource(R.string.common_update), onUpdate, Modifier.spoken(stringResource(R.string.regions_update_cd, m.name)), kind = ButtonKind.SECONDARY)
                BsIconButton(Icons.Outlined.DeleteOutline, stringResource(R.string.regions_delete_cd, m.name), { confirm = true }, filled = false, tint = Tokens.paper)
            }
        }
        if (running != null) Progress(running)
        if (confirm) Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.regions_delete_confirm, m.name), style = Type.small, color = Tokens.bone, modifier = Modifier.weight(1f))
            BsButton(stringResource(R.string.common_delete), { confirm = false; onDelete() }, kind = ButtonKind.DANGER)
            BsButton(stringResource(R.string.regions_keep), { confirm = false }, kind = ButtonKind.GHOST)
        }
        Rule()
    }
}

/** "5 minutes ago" for an ISO-8601 instant; the raw text if it doesn't parse. */
private fun relativeTime(iso: String): String = runCatching {
    android.text.format.DateUtils.getRelativeTimeSpanString(
        java.time.Instant.parse(iso).toEpochMilli(), System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
    ).toString().replaceFirstChar { it.lowercase() }
}.getOrDefault(iso)

/** What TalkBack says for a row's button: the action and the region ("Pause Oregon"), not just "Pause" in every row. */
private fun Modifier.spoken(text: String) = semantics { contentDescription = text }

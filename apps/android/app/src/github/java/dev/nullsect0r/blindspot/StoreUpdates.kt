package dev.nullsect0r.blindspot

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** GitHub flavour: the self-updater (src/play has the same API, opening the Play listing). */
object StoreUpdates {
    private val scope = CoroutineScope(Dispatchers.Main)

    fun check(ctx: Context, manual: Boolean) { scope.launch { Updater.check(ctx, quiet = !manual) } }

    /** The launch check (once per process) and the dialog. Hidden while driving. */
    @Composable
    fun Host(visible: Boolean) {
        val ctx = LocalContext.current
        LaunchedEffect(Unit) { if (!Updater.launchChecked) { Updater.launchChecked = true; Updater.check(ctx, quiet = true) } }
        val st by Updater.state.collectAsState()
        // Re-read the install permission each time the app comes back (e.g. from "Install unknown apps").
        var canInstall by remember { mutableStateOf(Updater.canInstall(ctx)) }
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) canInstall = Updater.canInstall(ctx) }
            owner.lifecycle.addObserver(obs)
            onDispose { owner.lifecycle.removeObserver(obs) }
        }
        if (!visible) return
        val s = st
        val (title, body) = when (s) {
            is Updater.State.Available -> stringResource(R.string.update_available) to stringResource(R.string.update_available_body, s.release.version, BuildConfig.VERSION_NAME) + "\n\n" + s.release.notes.take(600)
            is Updater.State.Downloading -> stringResource(R.string.update_downloading) to "${(s.fraction * 100).toInt()}%"
            is Updater.State.Installing -> stringResource(R.string.update_installing) to ""
            is Updater.State.UpToDate -> stringResource(R.string.update_up_to_date) to stringResource(R.string.update_up_to_date_body, BuildConfig.VERSION_NAME)
            is Updater.State.Failed -> stringResource(R.string.update_failed) to s.message
            else -> return
        }
        Dialog({ Updater.dismiss() }) {
            Column(Modifier.background(Tokens.ink2).border(1.dp, Tokens.line).padding(20.dp)) {
                Text(title, style = Type.h3, color = Tokens.bone)
                if (body.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(body, style = Type.small, color = Tokens.paper) }
                Spacer(Modifier.height(16.dp))
                when (s) {
                    is Updater.State.Available -> {
                        if (!canInstall) {
                            Text(stringResource(R.string.update_needs_permission), style = Type.small, color = Tokens.label)
                            Spacer(Modifier.height(8.dp))
                            BsButton(stringResource(R.string.update_allow), { Updater.openInstallPermission(ctx) }, Modifier.fillMaxWidth())
                        } else BsButton(stringResource(R.string.common_update), { scope.launch { Updater.install(ctx, s.release) } }, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        BsButton(stringResource(R.string.update_later), { Updater.dismiss() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                    }
                    is Updater.State.Failed -> {
                        s.release?.let { r -> BsButton(stringResource(R.string.common_try_again), { scope.launch { Updater.install(ctx, r) } }, Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp)) }
                        BsButton(stringResource(R.string.common_close), { Updater.dismiss() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                    }
                    is Updater.State.UpToDate -> BsButton(stringResource(R.string.common_ok), { Updater.dismiss() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                    else -> {}
                }
            }
        }
    }
}

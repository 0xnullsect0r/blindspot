package dev.nullsect0r.blindspot

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** GitHub flavour: the self-updater (src/play has the same API, opening the Play listing). */
object StoreUpdates {
    private val scope = CoroutineScope(Dispatchers.Main)

    fun check(ctx: Context, manual: Boolean) { scope.launch { Updater.check(quiet = !manual) } }

    /** The launch check (once per process) and the dialog. Hidden while driving. */
    @Composable
    fun Host(visible: Boolean) {
        val ctx = LocalContext.current
        LaunchedEffect(Unit) { if (!Updater.launchChecked) { Updater.launchChecked = true; Updater.check(quiet = true) } }
        val st by Updater.state.collectAsState()
        if (!visible) return
        val s = st
        val (title, body) = when (s) {
            is Updater.State.Available -> "Update available" to "Blindspot ${s.release.version} is out (you have ${BuildConfig.VERSION_NAME}).\n\n" + s.release.notes.take(600)
            is Updater.State.Downloading -> "Downloading" to "${(s.fraction * 100).toInt()}%"
            is Updater.State.Installing -> "Installing…" to ""
            is Updater.State.UpToDate -> "Up to date" to "You have the latest version, ${BuildConfig.VERSION_NAME}."
            is Updater.State.Failed -> "Update failed" to s.message
            else -> return
        }
        Dialog({ Updater.dismiss() }) {
            Column(Modifier.background(Tokens.ink2).border(1.dp, Tokens.line).padding(20.dp)) {
                Text(title, style = Type.h3, color = Tokens.bone)
                if (body.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(body, style = Type.small, color = Tokens.paper) }
                Spacer(Modifier.height(16.dp))
                when (s) {
                    is Updater.State.Available -> {
                        if (!Updater.canInstall(ctx)) {
                            Text("Android needs your permission for Blindspot to install updates.", style = Type.small, color = Tokens.label)
                            Spacer(Modifier.height(8.dp))
                            BsButton("Allow", { Updater.openInstallPermission(ctx) }, Modifier.fillMaxWidth())
                        } else BsButton("Update", { scope.launch { Updater.install(ctx, s.release) } }, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        BsButton("Later", { Updater.dismiss() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                    }
                    is Updater.State.Failed -> {
                        s.release?.let { r -> BsButton("Try again", { scope.launch { Updater.install(ctx, r) } }, Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp)) }
                        BsButton("Close", { Updater.dismiss() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                    }
                    is Updater.State.UpToDate -> BsButton("OK", { Updater.dismiss() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                    else -> {}
                }
            }
        }
    }
}

package dev.nullsect0r.blindspot.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.packs.PackWorker
import dev.nullsect0r.blindspot.ui.home.suggestedRegion
import dev.nullsect0r.blindspot.ui.theme.*
import kotlinx.coroutines.launch

/** First run, three steps (docs/spec/states.md): what it does, location (explained), your region. */
@Composable
fun Onboarding(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val g = (ctx.applicationContext as App).graph
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    val m = LocalMotion.current
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { step = 2 }
    fun finish() = scope.launch { g.settings.update { it.copy(onboarded = true) }; onDone() }
    val region = g.packs.bundledRegions.firstOrNull { it.id == suggestedRegion() }

    Column(Modifier.fillMaxSize().background(Tokens.ink).statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
        Row { (0..2).forEach { i -> Box(Modifier.weight(1f).height(3.dp).padding(end = 4.dp).background(if (i <= step) Tokens.accent else Tokens.line)) } }
        Spacer(Modifier.height(8.dp))
        Label("Step ${step + 1} of 3")
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = { fadeIn(tween(m.medium)) togetherWith fadeOut(tween(m.small)) }, label = "onboarding") { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 32.dp)) {
                when (s) {
                    0 -> {
                        Image(painterResource(R.drawable.icon_preview_default), null, Modifier.size(72.dp))
                        Spacer(Modifier.height(24.dp))
                        Text("Drive around the cameras.", style = Type.h1, color = Tokens.bone, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        Text("Blindspot plans routes that avoid automated licence-plate readers like Flock. It compares the fastest route with one that passes the fewest cameras, and lets you choose.", style = Type.body, color = Tokens.paper)
                        Spacer(Modifier.height(24.dp))
                        listOf(
                            Icons.Outlined.CloudOff to "Works offline: routing, the map and search run on your phone.",
                            Icons.Outlined.Lock to "Your location never leaves the phone. No accounts, no tracking.",
                            Icons.Outlined.Code to "Free and open source (AGPL-3.0).",
                        ).forEach { (i, t) -> ListRow(t, icon = i) }
                    }
                    1 -> {
                        Text("Location, only when you drive", style = Type.h1, color = Tokens.bone, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        Text("Blindspot uses your location to show where you are, to start routes from there, and for turn-by-turn and camera alerts. It is used on the phone only, and never sent anywhere.", style = Type.body, color = Tokens.paper)
                        Spacer(Modifier.height(12.dp))
                        Text("You can skip this and plan by searching or tapping the map.", style = Type.body, color = Tokens.label)
                    }
                    else -> {
                        Text("Download your state", style = Type.h1, color = Tokens.bone, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        Text("One download per state holds its roads, map, search and cameras. Use Wi-Fi if you can; it carries on in the background and resumes if interrupted.", style = Type.body, color = Tokens.paper)
                        Spacer(Modifier.height(12.dp))
                        Text("Suggested from your phone's time zone, not your location: ${region?.name ?: "Oregon"}.", style = Type.small, color = Tokens.label)
                    }
                }
            }
        }
        when (step) {
            0 -> BsButton("Continue", { step = 1 }, Modifier.fillMaxWidth())
            1 -> {
                BsButton("Allow location", {
                    val list = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
                    perms.launch(list.toTypedArray())
                }, Modifier.fillMaxWidth(), icon = Icons.Outlined.MyLocation)
                Spacer(Modifier.height(8.dp))
                BsButton("Not now", { step = 2 }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            }
            else -> {
                BsButton("Download ${region?.name ?: "Oregon"}", { PackWorker.start(ctx, region?.id ?: "oregon"); finish() }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Download)
                Spacer(Modifier.height(8.dp))
                BsButton("Choose later", { finish() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            }
        }
    }
}

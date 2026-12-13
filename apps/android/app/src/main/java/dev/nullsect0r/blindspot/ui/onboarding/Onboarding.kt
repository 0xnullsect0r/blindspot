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
import androidx.compose.ui.res.stringResource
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
        Label(stringResource(R.string.onboarding_step, step + 1, 3))
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = { fadeIn(tween(m.medium)) togetherWith fadeOut(tween(m.small)) }, label = "onboarding") { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 32.dp)) {
                when (s) {
                    0 -> {
                        AppIconPreview(false, Modifier.size(72.dp))
                        Spacer(Modifier.height(24.dp))
                        Text(stringResource(R.string.onboarding_intro_title), style = Type.h1, color = Tokens.bone, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.onboarding_intro_body), style = Type.body, color = Tokens.paper)
                        Spacer(Modifier.height(24.dp))
                        listOf(
                            Icons.Outlined.CloudOff to stringResource(R.string.onboarding_intro_offline),
                            Icons.Outlined.Lock to stringResource(R.string.onboarding_intro_private),
                            Icons.Outlined.Code to stringResource(R.string.onboarding_intro_open),
                        ).forEach { (i, t) -> ListRow(t, icon = i) }
                    }
                    1 -> {
                        Text(stringResource(R.string.onboarding_location_title), style = Type.h1, color = Tokens.bone, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.onboarding_location_body), style = Type.body, color = Tokens.paper)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.onboarding_location_skip), style = Type.body, color = Tokens.label)
                    }
                    else -> {
                        Text(stringResource(R.string.onboarding_region_title), style = Type.h1, color = Tokens.bone, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.onboarding_region_body), style = Type.body, color = Tokens.paper)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.onboarding_region_suggested, region?.name ?: "Oregon"), style = Type.small, color = Tokens.label)
                    }
                }
            }
        }
        when (step) {
            0 -> BsButton(stringResource(R.string.common_continue), { step = 1 }, Modifier.fillMaxWidth())
            1 -> {
                BsButton(stringResource(R.string.onboarding_allow_location), {
                    val list = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
                    perms.launch(list.toTypedArray())
                }, Modifier.fillMaxWidth(), icon = Icons.Outlined.MyLocation)
                Spacer(Modifier.height(8.dp))
                BsButton(stringResource(R.string.common_not_now), { step = 2 }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            }
            else -> {
                BsButton(stringResource(R.string.onboarding_region_download, region?.name ?: "Oregon"), { PackWorker.start(ctx, region?.id ?: "oregon"); finish() }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Download)
                Spacer(Modifier.height(8.dp))
                BsButton(stringResource(R.string.onboarding_choose_later), { finish() }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            }
        }
    }
}

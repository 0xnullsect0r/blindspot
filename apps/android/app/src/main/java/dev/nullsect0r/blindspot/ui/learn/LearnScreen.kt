package dev.nullsect0r.blindspot.ui.learn

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.theme.*

private data class Source(val title: String, val url: String)
private data class Topic(@StringRes val title: Int, @StringRes val body: Int, val sources: List<Source>)

/**
 * Learn (PLAN §10 #55): offline, sourced explainers. The site's /learn carries the long versions.
 * Titles and bodies are string resources; source titles stay as the linked pages' own titles.
 */
private val TOPICS = listOf(
    Topic(
        R.string.learn_alpr_title,
        R.string.learn_alpr_body,
        listOf(Source("EFF: Automated License Plate Readers", "https://sls.eff.org/technologies/automated-license-plate-readers-alprs"), Source("ACLU: You Are Being Tracked", "https://www.aclu.org/issues/privacy-technology/location-tracking/you-are-being-tracked")),
    ),
    Topic(
        R.string.learn_matters_title,
        R.string.learn_matters_body,
        listOf(Source("EFF: ALPR", "https://www.eff.org/pages/automated-license-plate-readers-alpr"), Source("Green v. City and County of San Francisco (9th Cir. 2014)", "https://cdn.ca9.uscourts.gov/datastore/opinions/2014/05/13/11-17394.pdf")),
    ),
    Topic(
        R.string.learn_works_title,
        R.string.learn_works_body,
        listOf(Source("Policing Project (NYU Law): ALPR", "https://www.policingproject.org/alpr")),
    ),
    Topic(
        R.string.learn_action_title,
        R.string.learn_action_body,
        listOf(Source("DeFlock", "https://deflock.me"), Source("Atlas of Surveillance (EFF)", "https://atlasofsurveillance.org")),
    ),
    Topic(
        R.string.learn_plans_title,
        R.string.learn_plans_body,
        emptyList(),
    ),
    Topic(
        R.string.learn_data_title,
        R.string.learn_data_body,
        listOf(Source("OpenStreetMap copyright", "https://www.openstreetmap.org/copyright")),
    ),
)

@Composable
fun LearnScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Screen(stringResource(R.string.learn_title), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            TOPICS.forEachIndexed { i, t ->
                NumberedRow(i + 1, stringResource(t.title), null)
                Text(stringResource(t.body), style = Type.body, color = Tokens.paper, modifier = Modifier.padding(start = 36.dp, top = 4.dp, bottom = 8.dp))
                t.sources.forEach { s ->
                    Text("→ " + s.title, style = Type.small, color = Tokens.accentBright,
                        modifier = Modifier.padding(start = 36.dp).heightIn(min = 48.dp).clickable(role = Role.Button) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }.padding(vertical = 8.dp))
                }
                Spacer(Modifier.height(12.dp))
            }
            Text(stringResource(R.string.learn_links_note), style = Type.small, color = Tokens.label)
        }
    }
}

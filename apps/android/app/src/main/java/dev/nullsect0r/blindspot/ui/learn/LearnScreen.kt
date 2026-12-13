package dev.nullsect0r.blindspot.ui.learn

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.ui.Screen
import dev.nullsect0r.blindspot.ui.theme.*

private data class Source(val title: String, val url: String)
private data class Topic(val title: String, val body: String, val sources: List<Source>)

/** Learn (PLAN §10 #55): offline, sourced explainers. The site's /learn carries the long versions. */
private val TOPICS = listOf(
    Topic(
        "What an ALPR is",
        "An automated license plate reader is a camera, usually on a pole, that photographs every passing car, reads its plate and stores the plate, the time and the place. Newer systems also record the car's make, colour and features. Reads are kept in a searchable database, often for weeks, and many agencies share them across a national network, so one search can show where a car has been.",
        listOf(Source("EFF: Automated License Plate Readers", "https://sls.eff.org/technologies/automated-license-plate-readers-alprs"), Source("ACLU: You Are Being Tracked", "https://www.aclu.org/issues/privacy-technology/location-tracking/you-are-being-tracked")),
    ),
    Topic(
        "Why it matters",
        "A record of where every car goes is a record of where people go: doctors, clinics, places of worship, protests, homes of friends. Reads are collected about everyone, not only suspects, and access is often loosely controlled. Misreads have led to innocent drivers being stopped at gunpoint, and investigations have found officers searching the networks for personal reasons.",
        listOf(Source("EFF: ALPR", "https://www.eff.org/pages/automated-license-plate-readers-alpr"), Source("Green v. City and County of San Francisco (9th Cir. 2014)", "https://cdn.ca9.uscourts.gov/datastore/opinions/2014/05/13/11-17394.pdf")),
    ),
    Topic(
        "Does it work?",
        "Vendors publish success stories; independent, peer-reviewed evidence that ALPR networks reduce crime is limited and mixed. When you read a claim, ask who measured it and against what.",
        listOf(Source("Policing Project (NYU Law): ALPR", "https://www.policingproject.org/alpr")),
    ),
    Topic(
        "What you can do",
        "Map cameras you see (Blindspot can submit them to OpenStreetMap, which DeFlock uses). Ask your city council what is installed, who can search it, how long reads are kept and who it is shared with. Public records requests work. Some cities have paused or cancelled their contracts after residents asked those questions.",
        listOf(Source("DeFlock", "https://deflock.me"), Source("Atlas of Surveillance (EFF)", "https://atlasofsurveillance.org")),
    ),
    Topic(
        "How Blindspot plans",
        "Each camera becomes a zone: a wedge the way it faces (your camera distance, 70°) plus a small circle around the pole, or a full circle if its direction is unknown. Blindspot asks the routing engine on your phone for the fastest route, finds the zones it crosses, excludes them and asks again, until the route is clean or no way round exists. A detour budget stops absurd detours; Balanced trades a minute or two for each camera avoided. None of this leaves your phone.",
        emptyList(),
    ),
    Topic(
        "Where the data comes from",
        "Cameras: OpenStreetMap via DeFlock (refreshed hourly on the pack server), Ghost Kit contributors' verified sightings, and your own marks. Map and roads: OpenStreetMap contributors (ODbL), Protomaps basemap, Valhalla routing. Cameras can be missing or out of date; treat the map as a guide.",
        listOf(Source("OpenStreetMap copyright", "https://www.openstreetmap.org/copyright")),
    ),
)

@Composable
fun LearnScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Screen("Learn", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            TOPICS.forEachIndexed { i, t ->
                NumberedRow(i + 1, t.title, null)
                Text(t.body, style = Type.body, color = Tokens.paper, modifier = Modifier.padding(start = 36.dp, top = 4.dp, bottom = 8.dp))
                t.sources.forEach { s ->
                    Text("→ " + s.title, style = Type.small, color = Tokens.accentBright,
                        modifier = Modifier.padding(start = 36.dp).heightIn(min = 40.dp).clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }.padding(vertical = 8.dp))
                }
                Spacer(Modifier.height(12.dp))
            }
            Text("Links open in your browser and need a connection; everything else here works offline.", style = Type.small, color = Tokens.label)
        }
    }
}

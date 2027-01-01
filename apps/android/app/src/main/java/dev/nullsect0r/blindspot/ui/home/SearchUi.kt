package dev.nullsect0r.blindspot.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.search.PoiCategory
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.search.ResultKind
import dev.nullsect0r.blindspot.search.SearchResult
import dev.nullsect0r.blindspot.ui.Format
import dev.nullsect0r.blindspot.ui.theme.BsIconButton
import dev.nullsect0r.blindspot.ui.theme.Chip
import dev.nullsect0r.blindspot.ui.theme.ListRow
import dev.nullsect0r.blindspot.ui.theme.Rule
import dev.nullsect0r.blindspot.ui.theme.Tokens
import dev.nullsect0r.blindspot.ui.theme.Type

/** The quick categories under the search box, in the order people reach for them while driving. */
val QUICK_CATEGORIES = listOf(
    PoiCategory.FOOD, PoiCategory.GAS, PoiCategory.COFFEE, PoiCategory.PARKING, PoiCategory.CHARGING,
    PoiCategory.GROCERIES, PoiCategory.PHARMACY, PoiCategory.HOTEL, PoiCategory.RESTROOM,
)

@Composable
fun categoryLabel(c: PoiCategory) = stringResource(
    when (c) {
        PoiCategory.FOOD -> R.string.search_cat_food
        PoiCategory.PIZZA -> R.string.search_cat_pizza
        PoiCategory.COFFEE -> R.string.search_cat_coffee
        PoiCategory.GAS -> R.string.search_cat_gas
        PoiCategory.CHARGING -> R.string.search_cat_charging
        PoiCategory.PARKING -> R.string.search_cat_parking
        PoiCategory.GROCERIES -> R.string.search_cat_groceries
        PoiCategory.PHARMACY -> R.string.search_cat_pharmacy
        PoiCategory.HOTEL -> R.string.search_cat_hotel
        PoiCategory.ATM -> R.string.search_cat_atm
        PoiCategory.BAR -> R.string.search_cat_bar
        PoiCategory.PARK -> R.string.search_cat_park
        PoiCategory.HOSPITAL -> R.string.search_cat_hospital
        PoiCategory.RESTROOM -> R.string.search_cat_restroom
    },
)

fun categoryIcon(c: PoiCategory): ImageVector = when (c) {
    PoiCategory.FOOD, PoiCategory.PIZZA -> Icons.Outlined.Restaurant
    PoiCategory.COFFEE -> Icons.Outlined.LocalCafe
    PoiCategory.GAS -> Icons.Outlined.LocalGasStation
    PoiCategory.CHARGING -> Icons.Outlined.EvStation
    PoiCategory.PARKING -> Icons.Outlined.LocalParking
    PoiCategory.GROCERIES -> Icons.Outlined.LocalGroceryStore
    PoiCategory.PHARMACY -> Icons.Outlined.LocalPharmacy
    PoiCategory.HOTEL -> Icons.Outlined.Hotel
    PoiCategory.ATM -> Icons.Outlined.LocalAtm
    PoiCategory.BAR -> Icons.Outlined.LocalBar
    PoiCategory.PARK -> Icons.Outlined.Park
    PoiCategory.HOSPITAL -> Icons.Outlined.LocalHospital
    PoiCategory.RESTROOM -> Icons.Outlined.Wc
}

/** One row of category chips (scrolls sideways); a chip searches its category around the map. */
@Composable
fun CategoryChips(onPick: (PoiCategory) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QUICK_CATEGORIES.forEach { c -> Chip(categoryLabel(c), icon = categoryIcon(c), color = Tokens.bone, onClick = { onPick(c) }) }
    }
}

/** Recent searches as chips, with a way to clear them. */
@Composable
fun RecentQueries(recent: List<String>, onPick: (String) -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    if (recent.isEmpty()) return
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        recent.forEach { q -> Chip(q, icon = Icons.Outlined.History, onClick = { onPick(q) }) }
        Chip(stringResource(R.string.search_recent_clear), icon = Icons.Outlined.Close, onClick = onClear)
    }
}

/**
 * The result list: number (as on the map), name, what it is, where and how far; a Directions button on each row
 * (Add stop when searching along the route). No matches: why, and categories to try instead.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchResults(
    results: List<SearchResult>, query: String, noPack: Boolean, searching: Boolean, along: Boolean, units: Units,
    onChoose: (SearchResult) -> Unit, onDirections: (SearchResult) -> Unit, onCategory: (PoiCategory) -> Unit, onNearInstead: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).background(Tokens.ink2).border(1.dp, Tokens.line).heightIn(max = 440.dp)) {
        if (results.isEmpty()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    when {
                        searching -> stringResource(R.string.search_searching)
                        noPack -> stringResource(R.string.search_no_pack)
                        along -> stringResource(R.string.search_nothing_along, query)
                        else -> stringResource(R.string.search_no_matches, query)
                    },
                    style = Type.small, color = Tokens.paper,
                )
                if (!searching && !noPack) {
                    if (along) Chip(stringResource(R.string.search_near_instead), Modifier.padding(top = 10.dp), icon = Icons.Outlined.MyLocation, color = Tokens.bone, onClick = onNearInstead)
                    Text(stringResource(R.string.search_try), style = Type.small, color = Tokens.label, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QUICK_CATEGORIES.take(6).forEach { c -> Chip(categoryLabel(c), icon = categoryIcon(c), color = Tokens.bone, onClick = { onCategory(c) }) }
                    }
                }
            }
        } else LazyColumn {
            itemsIndexed(results) { i, r ->
                val what = r.category?.let { categoryLabel(it) }
                val open = r.open?.let { stringResource(if (it) R.string.search_open else R.string.search_closed) }
                ListRow(
                    (if (i < 20) "${i + 1}  " else "") + r.name,
                    subtitle = listOfNotNull(what, open, r.detail, r.distanceM?.let { Format.distance(it, units) }).joinToString(" · ").ifBlank { null },
                    icon = r.category?.let(::categoryIcon) ?: when (r.kind) {
                        ResultKind.COORDINATE -> Icons.Outlined.GpsFixed
                        ResultKind.ZIP -> Icons.Outlined.Markunread
                        ResultKind.STATE, ResultKind.CITY, ResultKind.PLACE -> Icons.Outlined.LocationCity
                        ResultKind.STREET -> Icons.Outlined.Route
                        ResultKind.ADDRESS -> Icons.Outlined.Home
                        else -> Icons.Outlined.Place
                    },
                    onClick = { onChoose(r) },
                    trailing = {
                        if (along) BsIconButton(Icons.Outlined.AddLocationAlt, stringResource(R.string.search_add_stop), { onDirections(r) }, filled = false)
                        else BsIconButton(Icons.Outlined.Directions, stringResource(R.string.search_directions), { onDirections(r) }, filled = false)
                    },
                )
                Rule()
            }
        }
    }
}

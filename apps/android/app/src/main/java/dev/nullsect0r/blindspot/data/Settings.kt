package dev.nullsect0r.blindspot.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.nullsect0r.blindspot.BuildConfig
import dev.nullsect0r.blindspot.core.avoid.DetourBudget
import dev.nullsect0r.blindspot.core.avoid.PlanSettings
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.core.nav.AlertSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class MapStyle { DARK, NIGHT, SUNLIGHT }
enum class Units { IMPERIAL, METRIC }

/** Every user setting, stored as one JSON value in DataStore (never leaves the phone). */
@Serializable
data class AppSettings(
    val onboarded: Boolean = false,
    // Zones (Plan sheet)
    val rangeFt: Int = 250, // 75 m
    val directional: Boolean = true,
    // Detour budget; null = no limit for that part
    val budgetPct: Int? = 30,
    val budgetMin: Int? = 20,
    val avoidMinorRoads: Boolean = true,
    // Display
    val units: Units = Units.IMPERIAL,
    val mapStyle: MapStyle = MapStyle.DARK,
    val autoNight: Boolean = true,
    val showCameras: Boolean = true,
    val showCones: Boolean = true,
    val showRoute: Boolean = true,
    val hiddenBrands: Set<String> = emptySet(),
    val hiddenOperators: Set<String> = emptySet(),
    val hiddenSources: Set<String> = emptySet(),
    // Alerts
    val alertsOn: Boolean = true,
    val voiceOn: Boolean = true,
    val alertFarFt: Int = 1300,
    val alertNearFt: Int = 400,
    val alertVolume: Float = 1f,
    val alertSound: String = "chime",
    val mutedBrands: Set<String> = emptySet(),
    val quietStartMin: Int = 0,
    val quietEndMin: Int = 0,
    val showSpeed: Boolean = true,
    /** In-car alerts for Ghost Kit sightings on the route ahead (only when Ghost Kit is linked). */
    val ghostKitPinAlerts: Boolean = true,
    // Drive
    val btAutoStartAddress: String? = null,
    val btAutoStartName: String? = null,
    val startFreeDriveOnBoot: Boolean = false,
    // Data
    val packServer: String = BuildConfig.PACK_SERVER,
    val refreshHours: Int = 6,
    val refreshOnMobile: Boolean = true,
    val tripLogOn: Boolean = true,
    val tripRetentionDays: Int = 90,
    // Car display (docs/spec/car-display.md)
    val carDisplayOn: Boolean = false,
) {
    val rangeM get() = ZoneSettings.feetToM(rangeFt)
    fun zones() = ZoneSettings(rangeM = rangeM, directional = directional)
    fun budget() = DetourBudget(budgetPct?.toDouble(), budgetMin?.let { it * 60.0 })
    fun plan() = PlanSettings(budget = budget(), avoidMinorRoads = avoidMinorRoads)
    fun alerts() = AlertSettings(
        enabled = alertsOn, farM = alertFarFt * 0.3048, nearM = alertNearFt * 0.3048, mutedBrands = mutedBrands,
        quietStartMin = quietStartMin, quietEndMin = quietEndMin, speak = voiceOn,
    )
}

private val Context.store by preferencesDataStore("settings")

class SettingsRepo(private val ctx: Context, scope: CoroutineScope) {
    private val key = stringPreferencesKey("app")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    val flow: Flow<AppSettings> = ctx.store.data.map { p -> p[key]?.let { runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull() } ?: AppSettings() }
    val state: StateFlow<AppSettings> = flow.stateIn(scope, SharingStarted.Eagerly, runBlocking { flow.first() })

    val now: AppSettings get() = state.value

    suspend fun update(f: (AppSettings) -> AppSettings) {
        ctx.store.edit { p ->
            val cur = p[key]?.let { runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull() } ?: AppSettings()
            p[key] = json.encodeToString(AppSettings.serializer(), f(cur))
        }
    }
}

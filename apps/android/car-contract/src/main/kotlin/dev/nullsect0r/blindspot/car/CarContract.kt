package dev.nullsect0r.blindspot.car

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The car-display contract, version 1 (docs/spec/car-display.md). Blindspot publishes [NavState]
 * at 1–5 Hz and on every change; a display sends [Command]s. Every transport (local WebSocket,
 * in-process sink, bound service) carries exactly this JSON.
 */
object CarContract {
    const val VERSION = 1
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false; classDiscriminator = "type" }

    fun encode(s: NavState): String = json.encodeToString(Message.serializer(), Message.State(s))
    fun encode(r: RouteMessage): String = json.encodeToString(Message.serializer(), Message.Route(r))
    fun encode(c: Command): String = json.encodeToString(Message.serializer(), Message.Cmd(c))
    fun decode(text: String): Message = json.decodeFromString(Message.serializer(), text)
}

@Serializable
sealed interface Message {
    @Serializable @SerialName("state") data class State(val state: NavState, val contract: Int = CarContract.VERSION) : Message
    @Serializable @SerialName("route") data class Route(val route: RouteMessage, val contract: Int = CarContract.VERSION) : Message
    @Serializable @SerialName("command") data class Cmd(val command: Command, val contract: Int = CarContract.VERSION) : Message
    @Serializable @SerialName("hello") data class Hello(val app: String, val version: String, val contract: Int = CarContract.VERSION) : Message
}

@Serializable
enum class Mode { @SerialName("idle") IDLE, @SerialName("preview") PREVIEW, @SerialName("navigating") NAVIGATING, @SerialName("freedrive") FREEDRIVE, @SerialName("arrived") ARRIVED }

@Serializable
data class Maneuver(
    val type: String,
    val modifier: String? = null,
    val distanceM: Double,
    val street: String? = null,
    val exit: Int? = null,
    val instruction: String? = null,
)

@Serializable
data class LaneInfo(val indications: List<String>, val valid: Boolean)

@Serializable
data class CameraAlertInfo(val distanceM: Double, val brand: String? = null, val unavoidable: Boolean = false, val lat: Double, val lon: Double)

@Serializable
data class NavState(
    val mode: Mode,
    val next: Maneuver? = null,
    val then: Maneuver? = null,
    val lanes: List<LaneInfo> = emptyList(),
    val remainingM: Double? = null,
    val remainingS: Double? = null,
    /** ETA, epoch milliseconds. */
    val eta: Long? = null,
    val speedMps: Double? = null,
    val speedLimitKmh: Double? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val bearing: Double? = null,
    val cameras: List<CameraAlertInfo> = emptyList(),
    val muted: Boolean = false,
    /** Changes whenever a new route is sent; fetch it from the last [RouteMessage]. */
    val routeId: String? = null,
    val units: String = "imperial",
)

/** Sent once per route (and to each newly connected display). */
@Serializable
data class RouteMessage(val routeId: String, val polyline6: String, val option: String, val cameras: Int)

@Serializable
enum class Command {
    @SerialName("mute") MUTE, @SerialName("unmute") UNMUTE, @SerialName("recenter") RECENTER,
    @SerialName("cancelRoute") CANCEL_ROUTE, @SerialName("nextOption") NEXT_OPTION,
    @SerialName("startNavigation") START_NAVIGATION, @SerialName("startFreeDrive") START_FREE_DRIVE,
}

/** In-process transport (e.g. a Presentation on a USB-C/HDMI screen). */
fun interface CarDisplaySink { fun onMessage(json: String) }

package dev.nullsect0r.blindspot.engine

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.ValhallaException
import com.valhalla.valhalla.config.ValhallaConfigFactory
import com.valhalla.valhalla.config.ValhallaConfigManager
import com.valhalla.valhalla.files.ValhallaFile
import dev.nullsect0r.blindspot.core.valhalla.ValhallaCallException
import dev.nullsect0r.blindspot.core.valhalla.ValhallaEngine
import java.io.Closeable
import java.io.File

/**
 * Valhalla on the phone, over the tiles of every installed pack (one directory; packs of one build
 * share tile ids, so neighbouring states route across the border). One native actor for the
 * engine's life: building it maps the tiles, so reuse it and [close] it when packs change.
 */
class OnDeviceValhalla(context: Context, tilesDir: File) : Closeable {
    private val valhalla: Valhalla

    init {
        val base = ValhallaConfigFactory.usingTilesDir(tilesDir.absolutePath)
        val limits = base.serviceLimits
        // The planner sends the zones of every camera a candidate crossed; lift the HTTP-service caps.
        val config = base.copy(
            serviceLimits = limits?.copy(
                maxExcludePolygonsLength = 50_000_000,
                maxExcludePolygonsVertices = 2_000_000,
                auto = limits.auto?.copy(maxDistance = 6_000_000),
            ),
        )
        val file = ValhallaFile(context, "valhalla-blindspot.json")
        valhalla = Valhalla(context, config, ValhallaConfigManager(context, file))
    }

    /** The transport for core's [ValhallaEngine]: action name + request JSON → response JSON. */
    fun call(action: String, body: String): String = synchronized(this) {
        try {
            when (action) {
                "route" -> valhalla.routeRaw(body)
                "trace_attributes" -> valhalla.traceAttributesRaw(body)
                "sources_to_targets" -> valhalla.matrixRaw(body)
                else -> error("Unsupported action $action")
            }
        } catch (e: ValhallaException) {
            throw ValhallaCallException(codeOf(e), e.message ?: "Valhalla error")
        }
    }

    fun engine(): ValhallaEngine = ValhallaEngine(::call)

    override fun close() = valhalla.close()

    // Internal's message is ErrorResponse.toString(): "ErrorResponse(code=442, message=...)".
    private fun codeOf(e: ValhallaException): Int =
        Regex("""code=(\d+)""").find(e.message ?: "")?.groupValues?.get(1)?.toInt() ?: 0
}

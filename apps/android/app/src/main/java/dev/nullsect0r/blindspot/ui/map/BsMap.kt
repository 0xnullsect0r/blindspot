package dev.nullsect0r.blindspot.ui.map

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.geo.BBox
import dev.nullsect0r.blindspot.core.geo.LatLon
import dev.nullsect0r.blindspot.core.geo.Zones
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.CameraSource
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import dev.nullsect0r.blindspot.core.nav.Fix
import dev.nullsect0r.blindspot.data.MapStyle
import dev.nullsect0r.blindspot.ui.theme.Tokens
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import java.io.File

data class RouteLine(val kind: OptionKind, val points: List<LatLon>, val chosen: Boolean)

/** One-shot camera moves requested by the UI. */
sealed interface MapMove {
    data class To(val p: LatLon, val zoom: Double, val id: Long = System.nanoTime()) : MapMove
    data class Fit(val box: BBox, val paddingDp: Int = 64, val bottomDp: Int = 320, val id: Long = System.nanoTime()) : MapMove
    /** Pan by screen pixels (a car screen's drag). */
    data class ScrollBy(val dx: Float, val dy: Float, val id: Long = System.nanoTime()) : MapMove
    /** Zoom by [delta] levels around a screen point (null = the centre). */
    data class ZoomBy(val delta: Double, val x: Float? = null, val y: Float? = null, val id: Long = System.nanoTime()) : MapMove
}

data class MapData(
    val style: MapStyle = MapStyle.DARK,
    val pmtiles: List<File> = emptyList(),
    val cameras: List<Camera> = emptyList(),
    val zones: ZoneSettings = ZoneSettings(),
    val showCameras: Boolean = true,
    val showCones: Boolean = true,
    val showRoute: Boolean = true,
    val routes: List<RouteLine> = emptyList(),
    val routeCameraIds: Set<String> = emptySet(),
    val stops: List<LatLon> = emptyList(),
    val pin: LatLon? = null,
    /** Search results, numbered as in the list. */
    val results: List<LatLon> = emptyList(),
    val me: Fix? = null,
    /** Follow the car (navigation): tilted, heading-up, car low on screen. */
    val follow: Boolean = false,
    val outlines: List<BBox> = emptyList(),
    val markPreview: Pair<LatLon, Double?>? = null,
    /** Follow-mode tilt: 45° on the phone, steeper on a car's cluster for the look-ahead view. */
    val followTilt: Double = 45.0,
    /** The part of the map the user can see, in px of the map view (a car host covers the rest with its cards); null = all. */
    val visible: android.graphics.Rect? = null,
    /** Your-position marker size: car screens run at a low density, where the phone's size looks tiny. */
    val puckScale: Float = 1f,
    /** Ghost Kit's live sightings (mobile pins): soft zones, drawn as dashed rings until they expire. */
    val sightings: List<dev.nullsect0r.blindspot.ghostkit.Sighting> = emptyList(),
)

data class Viewport(val center: LatLon, val zoom: Double, val box: BBox, val bearing: Double)

private const val SRC_CAM = "cams"
private const val SRC_CONES = "cones"
private const val SRC_ROUTES = "routes"
private const val SRC_STOPS = "stops"
private const val SRC_ME = "me"
private const val SRC_OUTLINE = "outline"
private const val SRC_MARK = "mark"
private const val SRC_GK = "gk-sightings"

@Composable
fun BsMap(
    data: MapData,
    move: MapMove?,
    modifier: Modifier = Modifier,
    onTap: (LatLon) -> Unit = {},
    onLongPress: (LatLon) -> Unit = {},
    onCamera: (Camera) -> Unit = {},
    onViewport: (Viewport) -> Unit = {},
    bottomInsetDp: Int = 0,
    /** TextureView instead of SurfaceView: needed where the map is drawn into another surface (a car screen). */
    textureMode: Boolean = false,
    /** The map once it exists (a car screen pans and zooms it directly from the car's gestures). */
    onMap: (MapLibreMap) -> Unit = {},
    /** Checked every frame before the camera follows: false while the driver is moving the map. */
    followAllowed: () -> Boolean = { true },
    /** Render scale over the screen density (car screens: bigger roads, labels and icons at arm's length). */
    scale: Float = 1f,
    /** TalkBack can't long-press: an accessibility action with this label on the map view long-presses its centre. */
    longPressActionLabel: String? = null,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val owner = LocalLifecycleOwner.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLongPress)
    val camTap by rememberUpdatedState(onCamera)
    val vp by rememberUpdatedState(onViewport)
    val onMapReady by rememberUpdatedState(onMap)
    val followGate by rememberUpdatedState(followAllowed)
    val followNow by rememberUpdatedState(data.follow)
    val camsById = remember { HashMap<String, Camera>() }
    val styleKey = data.style to data.pmtiles.map { it.path }

    val view = remember {
        MapLibre.getInstance(ctx.applicationContext)
        MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(textureMode).pixelRatio(ctx.resources.displayMetrics.density * scale).attributionEnabled(false).logoEnabled(false).compassEnabled(false)).apply {
            onCreate(null)
            getMapAsync { m ->
                m.uiSettings.isRotateGesturesEnabled = true
                m.uiSettings.isTiltGesturesEnabled = false
                m.addOnMapClickListener { ll ->
                    val pt = m.projection.toScreenLocation(ll)
                    val box = android.graphics.RectF(pt.x - 18 * density, pt.y - 18 * density, pt.x + 18 * density, pt.y + 18 * density)
                    val clusters = m.queryRenderedFeatures(box, "cam-cluster")
                    if (clusters.isNotEmpty()) {
                        m.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, m.cameraPosition.zoom + 2), 300)
                        return@addOnMapClickListener true
                    }
                    val cams = m.queryRenderedFeatures(box, "cam-icon")
                    cams.firstOrNull()?.getStringProperty("id")?.let { id -> camsById[id]?.let { camTap(it); return@addOnMapClickListener true } }
                    tap(LatLon(ll.latitude, ll.longitude)); true
                }
                m.addOnMapLongClickListener { ll -> long(LatLon(ll.latitude, ll.longitude)); true }
                m.addOnCameraIdleListener {
                    val b = m.projection.visibleRegion.latLngBounds
                    val t = m.cameraPosition.target ?: return@addOnCameraIdleListener
                    vp(Viewport(LatLon(t.latitude, t.longitude), m.cameraPosition.zoom,
                        BBox(b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth), m.cameraPosition.bearing))
                }
                m.cameraPosition = CameraPosition.Builder().target(LatLng(44.0, -120.5)).zoom(5.5).build()
                map = m
                onMapReady(m)
            }
        }
    }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
        onDispose { owner.lifecycle.removeObserver(obs); view.onPause(); view.onStop(); view.onDestroy() }
    }

    // Style: rebuilt when the map style or the set of packs changes.
    LaunchedEffect(map, styleKey) {
        val m = map ?: return@LaunchedEffect
        style = null
        val json = if (data.pmtiles.isEmpty()) MapStyles.empty(data.style) else MapStyles.build(data.style, data.pmtiles)
        m.setStyle(Style.Builder().fromJson(json)) { s -> addOverlays(s, density * scale); style = s }
    }

    // Cameras (clustered to zoom 11).
    LaunchedEffect(style, data.cameras, data.showCameras, data.routeCameraIds) {
        val s = style ?: return@LaunchedEffect
        camsById.clear()
        val feats = if (!data.showCameras) emptyList() else data.cameras.map { c ->
            c.ids.forEach { camsById[it] = c }; camsById[c.id] = c
            Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply {
                addStringProperty("id", c.id)
                addBooleanProperty("onRoute", c.id in data.routeCameraIds)
                addBooleanProperty("user", c.source == CameraSource.USER && c.sources.size == 1)
            }
        }
        s.getSourceAs<GeoJsonSource>(SRC_CAM)?.setGeoJson(FeatureCollection.fromFeatures(feats))
    }

    // Cones from zoom 12, for cameras in view (recomputed when the view settles).
    var view0 by remember { mutableStateOf<BBox?>(null) }
    LaunchedEffect(style, data.cameras, data.zones, data.showCones, data.showCameras, view0) {
        val s = style ?: return@LaunchedEffect
        val box = view0
        val feats = if (!data.showCones || !data.showCameras || box == null) emptyList() else {
            val inView = data.cameras.filter { box.expand(500.0).contains(it.pos) }.take(3000)
            inView.flatMap { c -> Zones.forCamera(c, data.zones).map { z ->
                Feature.fromGeometry(Polygon.fromLngLats(listOf(z.closedRing().map { Point.fromLngLat(it.lon, it.lat) }))).apply { addBooleanProperty("onRoute", c.id in data.routeCameraIds) }
            } }
        }
        s.getSourceAs<GeoJsonSource>(SRC_CONES)?.setGeoJson(FeatureCollection.fromFeatures(feats))
    }

    // Routes: the chosen one draws along its path (300 ms), others are dashed bone.
    LaunchedEffect(style, data.routes, data.showRoute) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>(SRC_ROUTES) ?: return@LaunchedEffect
        fun fc(frac: Double) = FeatureCollection.fromFeatures(if (!data.showRoute) emptyList() else data.routes.sortedBy { it.chosen }.map { r ->
            val n = if (r.chosen) maxOf(2, (r.points.size * frac).toInt()) else r.points.size
            Feature.fromGeometry(LineString.fromLngLats(r.points.take(n).map { Point.fromLngLat(it.lon, it.lat) })).apply {
                addBooleanProperty("chosen", r.chosen); addStringProperty("kind", r.kind.name)
            }
        })
        val reduced = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        if (!reduced && data.routes.any { it.chosen && it.points.size > 20 }) {
            for (i in 1..10) { src.setGeoJson(fc(i / 10.0)); delay(30) }
        } else src.setGeoJson(fc(1.0))
    }

    LaunchedEffect(style, data.stops, data.pin, data.results) {
        val s = style ?: return@LaunchedEffect
        val feats = data.stops.mapIndexed { i, p ->
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                addStringProperty("icon", when (i) { 0 -> "stop-S"; data.stops.lastIndex -> "stop-D"; else -> "stop-$i" })
            }
        } + data.results.take(20).mapIndexed { i, p -> Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply { addStringProperty("icon", "result-${i + 1}") } } +
            listOfNotNull(data.pin?.let { p -> Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply { addStringProperty("icon", "pin") } })
        data.results.take(20).indices.forEach { i -> if (s.getImage("result-${i + 1}") == null) s.addImage("result-${i + 1}", MapIcons.result(density * scale, "${i + 1}").at(density * scale)) }
        data.stops.indices.forEach { i -> if (i in 1 until data.stops.lastIndex && s.getImage("stop-$i") == null) s.addImage("stop-$i", MapIcons.stop(density * scale, 'V', "$i").at(density * scale)) }
        s.getSourceAs<GeoJsonSource>(SRC_STOPS)?.setGeoJson(FeatureCollection.fromFeatures(feats))
    }

    // Your position, smoothed: GPS reports once a second, so the arrow (and the following camera) glide from the
    // last fix to the new one over that second instead of jumping.
    val shown = remember { arrayOf<Fix?>(null) }
    val lastFixAt = remember { longArrayOf(0L) }
    LaunchedEffect(style, data.me, map) {
        val s = style ?: return@LaunchedEffect
        val f = data.me
        val src = s.getSourceAs<GeoJsonSource>(SRC_ME) ?: return@LaunchedEffect
        if (f == null) { src.setGeoJson(FeatureCollection.fromFeatures(emptyList())); shown[0] = null; return@LaunchedEffect }
        val now = android.os.SystemClock.uptimeMillis()
        val gap = if (lastFixAt[0] == 0L) 0L else now - lastFixAt[0]
        lastFixAt[0] = now
        val from = shown[0]
        // A big jump (first fix, a teleport, a stale gap) is shown at once; a normal second is animated.
        val far = from == null || dev.nullsect0r.blindspot.core.geo.Geo.distance(from.pos, f.pos) > 200 || gap > 3000
        val dur = if (far) 0L else gap.coerceIn(250L, 1100L)
        val start = now
        val b0 = from?.bearingDeg ?: f.bearingDeg ?: 0.0
        // Nearly stopped, GPS headings are noise: hold the last one (arrow and camera alike).
        val b1 = if ((f.speedMps ?: 0.0) < 2.0) b0 else f.bearingDeg ?: b0
        val db = ((b1 - b0 + 540) % 360) - 180
        while (true) {
            val t = if (dur == 0L) 1.0 else ((android.os.SystemClock.uptimeMillis() - start).toDouble() / dur).coerceIn(0.0, 1.0)
            val pos = if (from == null || t >= 1.0) f.pos else LatLon(from.pos.lat + (f.pos.lat - from.pos.lat) * t, from.pos.lon + (f.pos.lon - from.pos.lon) * t)
            val brg = (b0 + db * t + 360) % 360
            val cur = f.copy(pos = pos, bearingDeg = brg)
            shown[0] = cur
            src.setGeoJson(FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(pos.lon, pos.lat)).apply { addNumberProperty("h", brg) }))
            if (followNow && followGate()) map?.let { m -> followCamera(m, cur, data, view.width, view.height, animate = false) }
            if (t >= 1.0) break
            androidx.compose.runtime.withFrameNanos { }
        }
    }

    LaunchedEffect(style, data.sightings) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_GK)?.setGeoJson(FeatureCollection.fromFeatures(data.sightings.map { g ->
            Feature.fromGeometry(Polygon.fromLngLats(listOf((0..36).map { i -> dev.nullsect0r.blindspot.core.geo.Geo.destination(g.pos, i * 10.0, g.radiusM).let { Point.fromLngLat(it.lon, it.lat) } })))
        }))
    }

    LaunchedEffect(style, data.outlines) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_OUTLINE)?.setGeoJson(FeatureCollection.fromFeatures(data.outlines.map { b ->
            Feature.fromGeometry(Polygon.fromLngLats(listOf(listOf(Point.fromLngLat(b.west, b.south), Point.fromLngLat(b.east, b.south), Point.fromLngLat(b.east, b.north), Point.fromLngLat(b.west, b.north), Point.fromLngLat(b.west, b.south)))))
        }))
    }

    LaunchedEffect(style, data.markPreview, data.zones) {
        val s = style ?: return@LaunchedEffect
        val mp = data.markPreview
        val feats = if (mp == null) emptyList() else Zones.forCamera(Camera("preview", mp.first, listOfNotNull(mp.second)), data.zones).map { z ->
            Feature.fromGeometry(Polygon.fromLngLats(listOf(z.closedRing().map { Point.fromLngLat(it.lon, it.lat) })))
        }
        s.getSourceAs<GeoJsonSource>(SRC_MARK)?.setGeoJson(FeatureCollection.fromFeatures(feats))
    }

    // Camera moves. Each once, after the style is in: setStyle() cancels a running camera animation, so a
    // move made while the style was loading (the first view at launch) used to be lost.
    var appliedMove by remember { mutableStateOf<MapMove?>(null) }
    LaunchedEffect(map, move, style != null) {
        val m = map ?: return@LaunchedEffect
        if (style == null || move == null || move === appliedMove) return@LaunchedEffect
        appliedMove = move
        when (val mv = move) {
            is MapMove.ScrollBy -> { m.scrollBy(-mv.dx, -mv.dy, 0); return@LaunchedEffect }
            is MapMove.ZoomBy -> {
                val pt = if (mv.x != null && mv.y != null) android.graphics.Point(mv.x.toInt(), mv.y.toInt()) else null
                m.animateCamera(if (pt != null) CameraUpdateFactory.zoomBy(mv.delta, pt) else CameraUpdateFactory.zoomBy(mv.delta), 200); return@LaunchedEffect
            }
            else -> {}
        }
        // Follow mode leaves a camera padding (the car low on the screen); MapLibre keeps it and adds it to
        // the next fit, which pushed a whole-route overview off the screen. Start each move from none.
        m.moveCamera(CameraUpdateFactory.paddingTo(0.0, 0.0, 0.0, 0.0))
        when (val mv = move) {
            is MapMove.To -> m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(mv.p.lat, mv.p.lon), mv.zoom), 300)
            is MapMove.Fit -> {
                val b = mv.box
                if (b.east - b.west < 1e-6 && b.north - b.south < 1e-6) m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(b.south, b.west), 15.0), 300)
                else {
                    val pad = (mv.paddingDp * density).toInt()
                    val v = data.visible
                    // Flat and north-up: a fit computed for the tilted follow view moved once the tilt reset.
                    val bounds = LatLngBounds.from(b.north, b.east, b.south, b.west)
                    if (v != null) m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 0.0, 0.0,
                        v.left + pad, v.top + pad, (view.width - v.right).coerceAtLeast(0) + pad, (view.height - v.bottom).coerceAtLeast(0) + pad), 300)
                    else m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 0.0, 0.0,
                        pad, (mv.paddingDp * density + 40 * density).toInt(), pad, (mv.bottomDp * density).toInt(),
                    ), 300)
                }
            }
            else -> {}
        }
    }

    // A bigger position arrow where asked (car screens): redraw the image itself at that size.
    LaunchedEffect(style, data.puckScale) {
        val s = style ?: return@LaunchedEffect
        if (data.puckScale != 1f) s.addImage("puck", MapIcons.puck(density * scale * data.puckScale).at(density * scale))
    }

    // Follow mode (navigation): the camera rides the smoothed position (above); here, the move into it.
    LaunchedEffect(map, data.follow) {
        val m = map ?: return@LaunchedEffect
        val f = shown[0] ?: data.me ?: return@LaunchedEffect
        if (data.follow && followGate()) followCamera(m, f, data, view.width, view.height, animate = true)
    }
    LaunchedEffect(map) { map?.uiSettings?.isTiltGesturesEnabled = false }

    AndroidView({ view }, modifier)
    // On the MapView itself: TalkBack focuses the view, not the Compose node around it.
    DisposableEffect(view, longPressActionLabel) {
        val id = longPressActionLabel?.let { label ->
            androidx.core.view.ViewCompat.addAccessibilityAction(view, label) { _, _ ->
                map?.cameraPosition?.target?.let { t -> long(LatLon(t.latitude, t.longitude)); true } ?: false
            }
        }
        onDispose { id?.let { androidx.core.view.ViewCompat.removeAccessibilityAction(view, it) } }
    }
    // Report the viewport for cones.
    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        m.addOnCameraIdleListener {
            if (m.cameraPosition.zoom >= 12) {
                val b = m.projection.visibleRegion.latLngBounds
                view0 = BBox(b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth)
            } else view0 = null
        }
    }
}

private fun c(color: androidx.compose.ui.graphics.Color) = color.toArgb()

/** MapLibre sizes an icon by its bitmap's density; mark ours with the scale they were drawn at. */
private fun Bitmap.at(d: Float): Bitmap = apply { density = (d * android.util.DisplayMetrics.DENSITY_DEFAULT).toInt() }

private fun addOverlays(s: Style, d: Float) {
    val t = Tokens
    s.addImage("cam", MapIcons.camera(d).at(d))
    s.addImage("cam-user", MapIcons.camera(d, user = true).at(d))
    s.addImage("puck", MapIcons.puck(d).at(d))
    s.addImage("stop-S", MapIcons.stop(d, 'S').at(d))
    s.addImage("stop-D", MapIcons.stop(d, 'D').at(d))
    s.addImage("pin", MapIcons.pin(d).at(d))

    s.addSource(GeoJsonSource(SRC_OUTLINE))
    s.addLayer(LineLayer("outline-line", SRC_OUTLINE).withProperties(lineColor(c(t.lineStrong)), lineWidth(1.5f), lineDasharray(arrayOf(4f, 3f))))

    s.addSource(GeoJsonSource(SRC_GK))
    s.addLayer(FillLayer("gk-fill", SRC_GK).withProperties(fillColor(c(t.bone)), fillOpacity(0.08f)))
    s.addLayer(LineLayer("gk-line", SRC_GK).withProperties(lineColor(c(t.bone)), lineWidth(1.5f), lineDasharray(arrayOf(2f, 2f))))

    s.addSource(GeoJsonSource(SRC_CONES))
    s.addLayer(FillLayer("cones-fill", SRC_CONES).withProperties(fillColor(c(t.danger)), fillOpacity(switchCase(get("onRoute"), literal(0.32f), literal(0.16f)))).apply { minZoom = 12f })
    s.addLayer(LineLayer("cones-line", SRC_CONES).withProperties(lineColor(c(t.danger)), lineWidth(1f), lineOpacity(0.7f)).apply { minZoom = 12f })

    s.addSource(GeoJsonSource(SRC_ROUTES))
    s.addLayer(LineLayer("route-alt", SRC_ROUTES).withFilter(not(get("chosen"))).withProperties(
        lineColor(c(t.paper)), lineWidth(interpolate(linear(), zoom(), stop(8, 2f), stop(16, 5f))), lineDasharray(arrayOf(2f, 1.5f)), lineJoin(Property.LINE_JOIN_ROUND)))
    s.addLayer(LineLayer("route-casing", SRC_ROUTES).withFilter(get("chosen")).withProperties(
        lineColor(c(t.ink)), lineWidth(interpolate(linear(), zoom(), stop(8, 6f), stop(16, 12f))), lineJoin(Property.LINE_JOIN_ROUND), lineCap(Property.LINE_CAP_ROUND)))
    s.addLayer(LineLayer("route-chosen", SRC_ROUTES).withFilter(get("chosen")).withProperties(
        lineColor(c(t.accent)), lineWidth(interpolate(linear(), zoom(), stop(8, 3.5f), stop(16, 8f))), lineJoin(Property.LINE_JOIN_ROUND), lineCap(Property.LINE_CAP_ROUND)))

    s.addSource(GeoJsonSource(SRC_MARK))
    s.addLayer(FillLayer("mark-fill", SRC_MARK).withProperties(fillColor(c(t.danger)), fillOpacity(0.25f)))
    s.addLayer(LineLayer("mark-line", SRC_MARK).withProperties(lineColor(c(t.danger)), lineWidth(1.5f), lineDasharray(arrayOf(2f, 2f))))

    s.addSource(GeoJsonSource(SRC_CAM, GeoJsonOptions().withCluster(true).withClusterMaxZoom(11).withClusterRadius(48)))
    // Clusters: size and fill step at 5 / 20 / 50 (FlockHopper), with the count written on them.
    s.addLayer(CircleLayer("cam-cluster", SRC_CAM).withFilter(has("point_count")).withProperties(
        circleColor(c(t.ink2)),
        circleStrokeColor(c(t.danger)),
        circleStrokeWidth(step(get("point_count"), literal(1.5f), stop(5, 2f), stop(20, 3f), stop(50, 4f))),
        circleRadius(step(get("point_count"), literal(13f), stop(5, 16f), stop(20, 20f), stop(50, 25f))),
    ))
    s.addLayer(SymbolLayer("cam-count", SRC_CAM).withFilter(has("point_count")).withProperties(
        textField(toString(get("point_count_abbreviated"))), textFont(arrayOf("Noto Sans Medium")), textSize(12f), textColor(c(t.bone)), textAllowOverlap(true)))
    // The static ring that stands in for FlockHopper's REC pulse, and a stronger ring for cameras on the chosen route.
    s.addLayer(CircleLayer("cam-ring", SRC_CAM).withFilter(not(has("point_count"))).withProperties(
        circleRadius(switchCase(get("onRoute"), literal(17f), literal(14f))), circleColor(c(t.danger)), circleOpacity(0f),
        circleStrokeColor(switchCase(get("onRoute"), color(c(t.bone)), color(c(t.danger)))),
        circleStrokeWidth(switchCase(get("onRoute"), literal(2.5f), literal(1f))), circleStrokeOpacity(0.8f)))
    s.addLayer(SymbolLayer("cam-icon", SRC_CAM).withFilter(not(has("point_count"))).withProperties(
        iconImage(switchCase(get("user"), literal("cam-user"), literal("cam"))), iconAllowOverlap(true), iconIgnorePlacement(true)))

    s.addSource(GeoJsonSource(SRC_STOPS))
    s.addLayer(SymbolLayer("stops", SRC_STOPS).withProperties(iconImage(get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true)))

    s.addSource(GeoJsonSource(SRC_ME))
    s.addLayer(SymbolLayer("me", SRC_ME).withProperties(iconImage("puck"), iconRotate(get("h")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true)))
}


/** The driver's view: the car low in the visible part of the map, heading-up when moving, zoom by speed. */
private fun followCamera(m: MapLibreMap, f: Fix, data: MapData, w: Int, h: Int, animate: Boolean) {
    if (h <= 0) return
    val sp = f.speedMps ?: 0.0
    val zoom = when { sp > 25 -> 15.0; sp > 15 -> 15.8; sp > 7 -> 16.4; else -> 16.8 }
    val v = data.visible ?: android.graphics.Rect(0, 0, w, h)
    val top = v.top + v.height() * 0.35
    val cur = m.cameraPosition
    // Zoom eases toward the speed's level so it never jumps between fixes.
    val z = if (animate) zoom else cur.zoom + (zoom - cur.zoom) * 0.08
    val pos = CameraPosition.Builder()
        .target(LatLng(f.pos.lat, f.pos.lon)).zoom(z)
        .bearing(f.bearingDeg ?: cur.bearing) // already smoothed and held when stopped (see the position loop)
        .tilt(data.followTilt).padding(v.left.toDouble(), top, (w - v.right).coerceAtLeast(0).toDouble(), (h - v.bottom).coerceAtLeast(0).toDouble()).build()
    if (animate) m.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 600) else m.moveCamera(CameraUpdateFactory.newCameraPosition(pos))
}

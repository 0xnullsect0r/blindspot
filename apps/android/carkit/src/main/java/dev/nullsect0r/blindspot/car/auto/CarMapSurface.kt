package dev.nullsect0r.blindspot.car.auto

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Draws a composable (Blindspot's own map) onto a car screen. Android Auto hands the app a Surface for the
 * map area of its main screen or of the instrument cluster; the surface backs a virtual display, and a
 * Presentation on that display hosts a ComposeView, so the car shows exactly the phone's map component.
 */
/**
 * [prefix] names the virtual display (`<prefix>-<name>`); [tag] is the log tag; [debug] logs every gesture.
 */
class CarMapSurface(
    private val car: CarContext,
    private val name: String,
    private val prefix: String = "blindspot",
    private val tag: String = "BlindspotCar",
    private val debug: Boolean = false,
    private val content: @Composable (visible: Rect?, input: CarInput) -> Unit,
) : SurfaceCallback {
    /** The car's gestures, for the map and the on-screen controls drawn by Blindspot. */
    val input = CarInput()
    private var root: android.view.View? = null
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var owner: SurfaceOwner? = null
    /** The part of the surface not covered by the car's own cards. */
    private val visible: MutableState<Rect?> = mutableStateOf(null)
    /** The area no car control ever covers (the visible area minus controls that come and go). */
    val stable: MutableState<Rect?> = mutableStateOf(null)

    fun register() = car.getCarService(AppManager::class.java).setSurfaceCallback(this)

    override fun onSurfaceAvailable(c: SurfaceContainer) {
        release()
        val surface = c.surface ?: return
        android.util.Log.i(tag, "$name surface ${c.width}x${c.height} dpi=${c.dpi}")
        if (c.width <= 0 || c.height <= 0) return
        val dm = car.getSystemService(DisplayManager::class.java)
        val vd = dm.createVirtualDisplay("$prefix-$name", c.width, c.height, c.dpi, surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        display = vd
        val o = SurfaceOwner().also { owner = it }
        val p = Presentation(car, vd.display)
        val view = ComposeView(p.context).apply { setContent { content(visible.value, input) } }
        root = view
        p.window?.decorView?.let { d ->
            d.setViewTreeLifecycleOwner(o); d.setViewTreeSavedStateRegistryOwner(o); d.setViewTreeViewModelStoreOwner(o)
        }
        view.setViewTreeLifecycleOwner(o); view.setViewTreeSavedStateRegistryOwner(o); view.setViewTreeViewModelStoreOwner(o)
        p.setContentView(view)
        runCatching { p.show() }.onFailure { release(); return }
        presentation = p
        o.resume()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) { android.util.Log.i(tag, "$name visible=$visibleArea"); visible.value = Rect(visibleArea) }
    override fun onStableAreaChanged(stableArea: Rect) { android.util.Log.i(tag, "$name stable=$stableArea"); stable.value = Rect(stableArea) }

    // The driver's gestures move the map directly, on the main thread, as they arrive. The first one hands the
    // map over from following the car (the follow loop checks input.userMoved every frame, so it never pulls
    // the camera back mid-gesture); Recenter hands it back.
    private var fling: android.animation.ValueAnimator? = null

    private fun takeOver(m: org.maplibre.android.maps.MapLibreMap) {
        fling?.cancel(); fling = null
        if (!input.userMoved) { m.cancelTransitions(); input.userMoved = true }
        input.freeLook.value = true
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        val m = input.map ?: return
        if (debug) android.util.Log.d(tag, "scroll $distanceX,$distanceY")
        takeOver(m)
        m.scrollBy(-distanceX, -distanceY, 0)
    }

    /** A fling keeps the map moving and slows it down, as a phone map does. */
    override fun onFling(velocityX: Float, velocityY: Float) {
        val m = input.map ?: return
        if (debug) android.util.Log.d(tag, "fling $velocityX,$velocityY")
        takeOver(m)
        var last = 0f
        val dur = 700L
        val vx = velocityX.coerceIn(-6000f, 6000f); val vy = velocityY.coerceIn(-6000f, 6000f)
        // Distance covered by a decelerating fling: v·t·(1 - t/2T), integrated per frame.
        fling = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                val step = f - last; last = f
                val k = dur / 1000f * 0.45f
                input.map?.scrollBy(vx * k * step, vy * k * step, 0)
            }
            start()
        }
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        val m = input.map ?: return
        if (debug) android.util.Log.d(tag, "scale $focusX,$focusY x$scaleFactor")
        if (scaleFactor <= 0f || scaleFactor.isNaN()) return
        takeOver(m)
        // A pinch arrives as a factor per step (ScaleGestureDetector style); a double tap as a single factor of 2.
        val delta = (Math.log(scaleFactor.toDouble()) / Math.log(2.0)).coerceIn(-2.0, 2.0)
        val by = (m.cameraPosition.zoom + delta).coerceIn(m.minZoomLevel, m.maxZoomLevel) - m.cameraPosition.zoom
        // About the fingers' midpoint (negative focus: the host means the centre).
        // Zoom, then put the pinched point back under the fingers. MapLibre's own zoom-about-a-point drifts when
        // the camera has padding (follow mode leaves some, to keep the car low): ~100 m per step at street zoom.
        val focus = if (focusX >= 0 && focusY >= 0) android.graphics.PointF(focusX, focusY) else null
        val geo = focus?.let { m.projection.fromScreenLocation(it) }
        m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.zoomBy(by))
        if (focus != null && geo != null) {
            val now = m.projection.toScreenLocation(geo)
            m.scrollBy(focus.x - now.x, focus.y - now.y, 0)
            if (debug) android.util.Log.d(tag, "zoom %.3f focusDrift %.1fm".format(m.cameraPosition.zoom, geo.distanceTo(m.projection.fromScreenLocation(focus))))
        }
    }

    /** A tap on the car screen becomes a touch on Blindspot's own controls (they are ordinary Compose buttons). */
    override fun onClick(x: Float, y: Float) {
        val v = root ?: return
        val t = android.os.SystemClock.uptimeMillis()
        val down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        val up = android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, x, y, 0)
        v.dispatchTouchEvent(down); v.dispatchTouchEvent(up)
        down.recycle(); up.recycle()
    }

    override fun onSurfaceDestroyed(c: SurfaceContainer) = release()

    fun release() {
        owner?.destroy(); owner = null
        runCatching { presentation?.dismiss() }; presentation = null
        display?.release(); display = null
        root = null; input.map = null; fling?.cancel(); fling = null
    }

    /** Lifecycle and saved state for the ComposeView, which lives outside any activity. */
    private class SurfaceOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val reg = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()
        override val lifecycle: Lifecycle get() = reg
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        override val viewModelStore: ViewModelStore get() = store
        init { saved.performRestore(null); reg.currentState = Lifecycle.State.CREATED }
        fun resume() { reg.currentState = Lifecycle.State.RESUMED }
        fun destroy() { reg.currentState = Lifecycle.State.DESTROYED; store.clear() }
    }
}

/** Shared between the surface (the car's gestures) and the map content. */
class CarInput {
    var map: org.maplibre.android.maps.MapLibreMap? = null
    /** The driver moved the map: stop following the car until Recenter (state, for the interface). */
    val freeLook = androidx.compose.runtime.mutableStateOf(false)
    /** The same, read every frame by the follow loop (set before the interface recomposes). */
    @Volatile var userMoved = false
    /** Recenter: the map follows again. */
    fun release() { userMoved = false; freeLook.value = false }
}


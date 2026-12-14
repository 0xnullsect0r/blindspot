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
class CarMapSurface(private val car: CarContext, private val name: String, private val content: @Composable (visible: Rect?, input: CarInput) -> Unit) : SurfaceCallback {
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
        android.util.Log.i("BlindspotCar", "$name surface ${c.width}x${c.height} dpi=${c.dpi}")
        if (c.width <= 0 || c.height <= 0) return
        val dm = car.getSystemService(DisplayManager::class.java)
        val vd = dm.createVirtualDisplay("blindspot-$name", c.width, c.height, c.dpi, surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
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

    override fun onVisibleAreaChanged(visibleArea: Rect) { android.util.Log.i("BlindspotCar", "$name visible=$visibleArea"); visible.value = Rect(visibleArea) }
    override fun onStableAreaChanged(stableArea: Rect) { android.util.Log.i("BlindspotCar", "$name stable=$stableArea"); stable.value = Rect(stableArea) }

    // Drag and pinch move the map directly; a drag also stops following the car until Recenter.
    override fun onScroll(distanceX: Float, distanceY: Float) { input.map?.scrollBy(-distanceX, -distanceY, 0); input.freeLook.value = true }
    override fun onFling(velocityX: Float, velocityY: Float) {}
    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        val m = input.map ?: return
        // The host sends -1 for a double tap (zoom in one level); otherwise a pinch factor.
        val delta = if (scaleFactor == -1f) 1.0 else Math.log(scaleFactor.toDouble()) / Math.log(2.0)
        val pt = if (focusX >= 0 && focusY >= 0) android.graphics.Point(focusX.toInt(), focusY.toInt()) else null
        if (pt != null) m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.zoomBy(delta, pt)) else m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.zoomBy(delta))
        input.freeLook.value = true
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
        root = null; input.map = null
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
    /** The driver moved the map: stop following the car until Recenter. */
    val freeLook = androidx.compose.runtime.mutableStateOf(false)
}

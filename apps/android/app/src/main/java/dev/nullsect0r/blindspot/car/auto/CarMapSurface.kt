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
class CarMapSurface(private val car: CarContext, private val name: String, private val content: @Composable (visible: Rect?) -> Unit) : SurfaceCallback {
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var owner: SurfaceOwner? = null
    /** The part of the surface not covered by the car's own cards. */
    private val visible: MutableState<Rect?> = mutableStateOf(null)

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
        val view = ComposeView(p.context).apply { setContent { content(visible.value) } }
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

    override fun onSurfaceDestroyed(c: SurfaceContainer) = release()

    fun release() {
        owner?.destroy(); owner = null
        runCatching { presentation?.dismiss() }; presentation = null
        display?.release(); display = null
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

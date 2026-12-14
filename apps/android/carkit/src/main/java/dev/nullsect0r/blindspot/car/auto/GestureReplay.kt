package dev.nullsect0r.blindspot.car.auto

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/**
 * Debug builds only: replays the gesture streams Android Auto sends a navigation app's surface (pinch as a
 * 60 Hz run of scale factors, drag as scroll steps, fling as one velocity), so the car's touch handling can be
 * tested on the desktop head unit, whose mouse can't pinch or fling.
 *   adb shell am broadcast -a dev.nullsect0r.blindspot.DEBUG_GESTURE --es g "pinch-in|pinch-out|drag|fling|drag-pinch"
 */
object GestureReplay {
    fun attach(ctx: Context, surface: CarMapSurface, lifecycle: Lifecycle, action: String = "dev.nullsect0r.blindspot.DEBUG_GESTURE") {
        val h = Handler(Looper.getMainLooper())
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val cx = 700f; val cy = 360f
                var t = 0L
                fun at(ms: Long, f: () -> Unit) { t += ms; h.postDelayed(f, t) }
                fun pinch(total: Float, steps: Int) {
                    val k = Math.pow(total.toDouble(), 1.0 / steps).toFloat()
                    repeat(steps) { at(16) { surface.onScale(cx, cy, k) } }
                }
                fun drag(dx: Float, dy: Float, steps: Int) = repeat(steps) { at(16) { surface.onScroll(-dx / steps, -dy / steps) } }
                when (i.getStringExtra("g")) {
                    "pinch-in" -> pinch(2.5f, 30)
                    "pinch-out" -> pinch(0.4f, 30)
                    "drag" -> drag(-300f, 120f, 25)
                    "fling" -> { drag(-120f, 40f, 6); at(16) { surface.onFling(-2400f, 800f) } }
                    "drag-pinch" -> { drag(200f, -80f, 15); pinch(1.8f, 20); drag(-100f, 60f, 10); pinch(0.7f, 15) }
                    "double-tap" -> at(16) { surface.onScale(-1f, -1f, 2f) }
                }
            }
        }
        ContextCompat.registerReceiver(ctx, rx, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)
        lifecycle.addObserver(object : DefaultLifecycleObserver { override fun onDestroy(owner: LifecycleOwner) { runCatching { ctx.unregisterReceiver(rx) } } })
    }
}

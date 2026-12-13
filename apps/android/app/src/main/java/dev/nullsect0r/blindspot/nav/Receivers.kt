package dev.nullsect0r.blindspot.nav

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.MainActivity
import dev.nullsect0r.blindspot.R

/**
 * Car Bluetooth auto start (beyond FlockHopper): when the chosen device connects, offer free
 * drive. Android doesn't let a background broadcast start location tracking, so it is a
 * one-tap notification ("Start free drive") rather than a silent start.
 */
class BtReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val g = (ctx.applicationContext as App).graph
        val want = g.settings.now.btAutoStartAddress ?: return
        val dev = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (dev.address != want) return
        if (g.nav.mode.value == Mode.NAVIGATING || g.nav.mode.value == Mode.FREEDRIVE) return
        offerFreeDrive(ctx, g.settings.now.btAutoStartName ?: ctx.getString(R.string.bt_your_car))
    }

    companion object {
        const val CHANNEL = "autostart"

        fun offerFreeDrive(ctx: Context, what: String) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_car_connected), NotificationManager.IMPORTANCE_HIGH))
            // Through the app, not straight to the service: Android 14+ refuses a location foreground service
            // started from the background (the service crashed), and the app in front is allowed.
            val start = PendingIntent.getActivity(ctx, 10, Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_FREE_DRIVE), PendingIntent.FLAG_IMMUTABLE)
            val open = start
            runCatching {
                nm.notify(12, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(ctx.getString(R.string.bt_connected_title, what)).setContentText(ctx.getString(R.string.bt_connected_text))
                    .setContentIntent(open).setAutoCancel(true)
                    .addAction(0, ctx.getString(R.string.shortcut_free_long), start).build())
            }
        }
    }
}

/** Start on boot (FlockHopper Android): if a car is chosen, the Bluetooth receiver does the rest; re-arm refresh work. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val g = (ctx.applicationContext as App).graph
        dev.nullsect0r.blindspot.packs.DeltaWorker.schedule(ctx, g.settings.now.refreshHours, g.settings.now.refreshOnMobile)
    }
}

/** Quick Settings tile: free drive on/off. */
class FreeDriveTile : TileService() {
    private val g get() = (application as App).graph

    override fun onStartListening() {
        qsTile?.apply {
            state = if (g.nav.mode.value == Mode.FREEDRIVE) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = getString(R.string.free_drive)
            updateTile()
        }
    }

    override fun onClick() {
        if (g.nav.mode.value == Mode.FREEDRIVE) NavService.stop(this)
        else {
            // Opens the app into free drive: a tile is background to Android, which refuses to start a location
            // foreground service from there (Android 14+), so the service would crash.
            val i = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_FREE_DRIVE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
        }
        onStartListening()
    }
}

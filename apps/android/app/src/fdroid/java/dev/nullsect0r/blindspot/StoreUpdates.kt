package dev.nullsect0r.blindspot

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable

/**
 * F-Droid flavour: F-Droid builds the app from source and its client installs the updates, so there
 * is no self-updater and no install permission. "Check for updates" opens the app in the F-Droid
 * client (which answers market:// links), or its f-droid.org page.
 */
object StoreUpdates {
    fun check(ctx: Context, manual: Boolean) {
        if (!manual) return
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(market) }.onFailure {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/${ctx.packageName}/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    @Composable fun Host(@Suppress("UNUSED_PARAMETER") visible: Boolean) {}
}

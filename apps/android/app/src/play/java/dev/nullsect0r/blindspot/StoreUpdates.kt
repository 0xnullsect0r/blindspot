package dev.nullsect0r.blindspot

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable

/**
 * Play flavour: no Google libraries at all (PLAN §3), so no Play Core in-app updates. Play
 * updates the app itself; "Check for updates" opens the listing.
 */
object StoreUpdates {
    fun check(ctx: Context, manual: Boolean) {
        if (!manual) return
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(market) }.onFailure {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    @Composable fun Host(@Suppress("UNUSED_PARAMETER") visible: Boolean) {}
}

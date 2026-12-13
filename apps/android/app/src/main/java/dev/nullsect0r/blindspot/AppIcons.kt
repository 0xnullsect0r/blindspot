package dev.nullsect0r.blindspot

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The app-icon choice (Ari, 2026-12-12): two launcher `activity-alias`es point at MainActivity;
 * exactly one is enabled. Works the same in the github and play flavours (nothing store-specific).
 */
enum class AppIcon(val alias: String, val label: String) {
    DEFAULT(".LauncherDefault", "Blindspot"),
    LINE(".LauncherLine", "Line (Arcticons style)");

    companion object {
        /** LINE is disabled in the manifest, so it is on only when explicitly enabled. */
        fun current(ctx: Context): AppIcon = if (state(ctx, LINE) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) LINE else DEFAULT

        private fun state(ctx: Context, i: AppIcon) = ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx.packageName, ctx.packageName + i.alias))

        fun set(ctx: Context, icon: AppIcon) {
            val pm = ctx.packageManager
            // Enable the new one first so there is never a moment without a launcher entry.
            pm.setComponentEnabledSetting(ComponentName(ctx.packageName, ctx.packageName + icon.alias), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            entries.filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(ComponentName(ctx.packageName, ctx.packageName + it.alias), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

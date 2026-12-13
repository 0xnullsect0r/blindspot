package dev.nullsect0r.blindspot

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes

/**
 * The app-icon choice (Ari, 2026-12-12): two launcher `activity-alias`es point at MainActivity;
 * exactly one is enabled. Works the same in the github and play flavours (nothing store-specific).
 */
enum class AppIcon(val alias: String, @StringRes val label: Int) {
    DEFAULT(".LauncherDefault", R.string.app_name),
    LINE(".LauncherLine", R.string.app_icon_line);

    companion object {
        /** LINE is disabled in the manifest, so it is on only when explicitly enabled. */
        fun current(ctx: Context): AppIcon = if (state(ctx, LINE) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) LINE else DEFAULT

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("icon", Context.MODE_PRIVATE)

        /** What the user picked (applied when the app leaves the screen). */
        fun chosen(ctx: Context): AppIcon = prefs(ctx).getString("pending", null)?.let { n -> entries.firstOrNull { it.name == n } } ?: current(ctx)

        /**
         * Disabling the alias the app was launched from makes Android close the task, so the switch
         * waits until Blindspot is in the background ([applyPending], from App's process observer).
         */
        fun request(ctx: Context, icon: AppIcon) {
            if (icon == current(ctx)) prefs(ctx).edit().remove("pending").apply() else prefs(ctx).edit().putString("pending", icon.name).apply()
        }

        fun applyPending(ctx: Context) {
            val n = prefs(ctx).getString("pending", null) ?: return
            entries.firstOrNull { it.name == n }?.let { set(ctx, it) }
            prefs(ctx).edit().remove("pending").apply()
        }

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

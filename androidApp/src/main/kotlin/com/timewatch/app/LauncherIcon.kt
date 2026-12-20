package com.timewatch.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Picks the launcher icon: the Christmas one (red, Santa hat) while the Christmas theme is on, else the green one.
 * Each icon is an activity-alias in the manifest; exactly one is enabled. Called when the app is left, so the
 * home screen never changes under the user's finger.
 */
object LauncherIcon {
    fun update(context: Context, holidayThemes: Boolean) {
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        val christmas = holidayThemes && com.timewatch.shared.time.Seasons.isChristmas(today)
        set(context, "LauncherChristmas", christmas)
        set(context, "LauncherDefault", !christmas)
    }

    private fun set(context: Context, alias: String, enabled: Boolean) {
        val component = ComponentName(context.packageName, "com.timewatch.app.$alias")
        val pm = context.packageManager
        val wanted = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val current = pm.getComponentEnabledSetting(component)
        val effective = if (current == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
            if (alias == "LauncherDefault") PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else current
        if (effective != wanted) pm.setComponentEnabledSetting(component, wanted, PackageManager.DONT_KILL_APP)
    }
}

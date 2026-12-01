package com.anod.appwatcher.autoinstall

import android.content.Context

/** Packages the user opted in to silent auto-install. Empty by default, so new apps are never included. */
class AutoInstallStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("auto_install", Context.MODE_PRIVATE)

    fun isEnabled(packageName: String): Boolean = packageName in all()

    fun set(packageName: String, enabled: Boolean) {
        val updated = all().toMutableSet()
        if (enabled) updated.add(packageName) else updated.remove(packageName)
        prefs.edit().putStringSet(KEY, updated).apply()
    }

    fun all(): Set<String> = prefs.getStringSet(KEY, emptySet()) ?: emptySet()

    private companion object {
        const val KEY = "packages"
    }
}

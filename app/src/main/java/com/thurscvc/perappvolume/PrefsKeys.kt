package com.thurscvc.perappvolume

import android.content.Context
import android.content.SharedPreferences

object PrefsKeys {
    const val GROUP = "per_app_volume"
    const val ENABLED = "enabled"
    const val SYSTEM_SERVER_ENABLED = "system_server_enabled"
    const val MANAGED_APPS = "managed_apps"
    const val DEFAULT_PERCENT = 0

    fun volumeKey(packageName: String) = "volume_$packageName"

    fun appEnabledKey(packageName: String) = "app_enabled_$packageName"

    fun rememberKey(packageName: String) = "remember_$packageName"

    fun rememberedValueKey(packageName: String) = "remembered_value_$packageName"

    fun backgroundReadKey(packageName: String) = "background_read_$packageName"

    fun restoreKey(packageName: String) = "restore_$packageName"

    fun encodeManagedApps(packages: Collection<String>): String =
        packages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "system" && it != "android" }
            .distinct()
            .sorted()
            .joinToString("\n")

    fun decodeManagedApps(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "system" && it != "android" }
            .distinct()
            .toList()
    }
}

object UiPrefs {
    private const val FILE = "ui"
    const val GLASS = "glass"
    const val HIDE_ICON = "hide_icon"

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

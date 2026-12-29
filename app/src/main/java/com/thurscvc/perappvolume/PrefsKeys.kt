package com.thurscvc.perappvolume

import android.content.Context
import android.content.SharedPreferences

object PrefsKeys {
    const val GROUP = "per_app_volume"
    const val SYSTEM_SERVER_ENABLED = "system_server_enabled"
    const val MANAGED_APPS = "managed_apps"
    const val DEFAULT_PERCENT = 0

    const val GLOBAL_LOCK_ENABLED = "global_lock_enabled"
    const val GLOBAL_LOCK_PERCENT = "global_lock_percent"
    const val GLOBAL_LOCK_PER_APP_PRIORITY = "global_lock_per_app_priority"
    const val GLOBAL_LOCK_MEDIA = "global_lock_media"
    const val GLOBAL_LOCK_RING = "global_lock_ring"
    const val GLOBAL_LOCK_NOTIFICATION = "global_lock_notification"
    const val GLOBAL_LOCK_ALARM = "global_lock_alarm"

    const val ACTION_QUERY_SUBSPACE = "io.github.thurscvc.perappvolume.QUERY_SUBSPACE"
    const val EXTRA_RECEIVER = "receiver"
    const val EXTRA_QUERY_TYPE = "type"
    const val EXTRA_CALLER = "caller"
    const val EXTRA_USER_ID = "user_id"
    const val EXTRA_PACKAGES = "packages"
    const val QUERY_TYPE_LIST = "list"
    const val QUERY_TYPE_ICONS = "icons"

    fun appKey(packageName: String, userId: Int): String =
        if (userId == 0) packageName else "u$userId:$packageName"

    fun parseUserId(appKey: String): Int {
        if (!appKey.startsWith("u")) return 0
        val sep = appKey.indexOf(':')
        if (sep <= 1) return 0
        return appKey.substring(1, sep).toIntOrNull() ?: 0
    }

    fun parsePackageName(appKey: String): String {
        if (!appKey.startsWith("u")) return appKey
        val sep = appKey.indexOf(':')
        if (sep <= 1) return appKey
        return if (appKey.substring(1, sep).toIntOrNull() != null) {
            appKey.substring(sep + 1)
        } else {
            appKey
        }
    }

    fun volumeKey(appKey: String) = "volume_$appKey"

    fun appEnabledKey(appKey: String) = "app_enabled_$appKey"

    fun rememberKey(appKey: String) = "remember_$appKey"

    fun rememberedValueKey(appKey: String) = "remembered_value_$appKey"

    fun backgroundReadKey(appKey: String) = "background_read_$appKey"

    fun lockKey(appKey: String) = "lock_$appKey"

    fun restoreKey(appKey: String) = "restore_$appKey"

    fun encodeManagedApps(keys: Collection<String>): String =
        keys
            .asSequence()
            .map { it.trim() }
            .filter { key ->
                val pkg = parsePackageName(key)
                pkg.isNotEmpty() && pkg != "system" && pkg != "android"
            }
            .distinct()
            .sorted()
            .joinToString("\n")

    fun decodeManagedApps(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { key ->
                val pkg = parsePackageName(key)
                pkg.isNotEmpty() && pkg != "system" && pkg != "android"
            }
            .distinct()
            .toList()
    }
}

object UiPrefs {
    private const val FILE = "ui"
    const val BOTTOM_BAR_STYLE = "bottom_bar_mode"
    const val CLASSIC_BOTTOM_BAR_BLUR = "classic_bottom_bar_blur"
    const val TOP_BAR_BLUR = "top_bar_blur"
    const val NAV_RAIL_EXPANDED = "nav_rail_expanded"
    const val HIDE_ICON = "hide_icon"
    const val LAST_ACTIVE = "last_active"
    const val LAST_API = "last_api"
    const val LAST_SYSTEM_SCOPE = "last_system_scope"

    const val BOTTOM_BAR_CLASSIC = 0
    const val BOTTOM_BAR_IOS = 1
    const val BOTTOM_BAR_OS4 = 2

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getBottomBarStyle(prefs: SharedPreferences): Int =
        prefs.getInt(BOTTOM_BAR_STYLE, BOTTOM_BAR_CLASSIC).coerceIn(0, 2)

    fun cardExpandedKey(appKey: String) = "card_expanded_$appKey"

    fun subspaceUserLabelKey(userId: Int) = "subspace_user_label_$userId"

    fun subspaceAppLabelKey(appKey: String) = "subspace_app_label_$appKey"
}

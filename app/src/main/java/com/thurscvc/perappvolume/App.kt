package com.thurscvc.perappvolume

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

data class FrameworkInfo(
    val name: String,
    val version: String,
    val versionCode: Long,
    val api: Int,
)

class App : Application(), XposedServiceHelper.OnServiceListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bindTimeoutRunnable = Runnable {
        if (service == null && framework != null) {
            framework = null
            hasSystemScope = false
            UiPrefs.get(this).edit()
                .putBoolean(UiPrefs.LAST_ACTIVE, false)
                .apply()
        }
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext

        val uiPrefs = UiPrefs.get(this)
        val hidden = uiPrefs.getBoolean(UiPrefs.HIDE_ICON, false)
        setLauncherVisible(this, !hidden)

        if (uiPrefs.getBoolean(UiPrefs.LAST_ACTIVE, false)) {
            framework = FrameworkInfo(
                name = "LSPosed",
                version = "",
                versionCode = 0L,
                api = uiPrefs.getInt(UiPrefs.LAST_API, 100),
            )
            hasSystemScope = uiPrefs.getBoolean(UiPrefs.LAST_SYSTEM_SCOPE, false)
            mainHandler.postDelayed(bindTimeoutRunnable, 500L)
        }

        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(bound: XposedService) {
        val info = runCatching {
            FrameworkInfo(
                name = bound.frameworkName,
                version = bound.frameworkVersion,
                versionCode = bound.frameworkVersionCode,
                api = bound.apiVersion,
            )
        }.getOrNull()

        val remote = runCatching {
            bound.getRemotePreferences(PrefsKeys.GROUP)
        }.getOrNull()

        mainHandler.post {
            mainHandler.removeCallbacks(bindTimeoutRunnable)
            prefs = remote
            framework = info
            service = bound
            refreshState()
            UiPrefs.get(this).edit()
                .putBoolean(UiPrefs.LAST_ACTIVE, info != null)
                .putInt(UiPrefs.LAST_API, info?.api ?: 100)
                .putBoolean(UiPrefs.LAST_SYSTEM_SCOPE, hasSystemScope)
                .apply()
        }
    }

    override fun onServiceDied(bound: XposedService) {
        mainHandler.post {
            mainHandler.removeCallbacks(bindTimeoutRunnable)
            prefs = null
            framework = null
            service = null
            hasSystemScope = false
            scope = emptyList()
            managedApps = emptyList()
            UiPrefs.get(this).edit()
                .putBoolean(UiPrefs.LAST_ACTIVE, false)
                .apply()
        }
    }

    companion object {
        private var appContext: Context? = null
        var prefs by mutableStateOf<SharedPreferences?>(null)
            private set

        var framework by mutableStateOf<FrameworkInfo?>(null)
            private set

        var hasSystemScope by mutableStateOf(false)
            private set

        var scope by mutableStateOf<List<String>>(emptyList())
            private set

        var managedApps by mutableStateOf<List<String>>(emptyList())
            private set

        /** Active list shown and controlled by the UI according to activation mode. */
        val activeApps: List<String>
            get() = if (hasSystemScope) managedApps else scope

        private var service by mutableStateOf<XposedService?>(null)

        fun refreshState() {
            val currentService = service ?: return
            val rawScope = runCatching { currentService.scope }.getOrDefault(emptyList())
            val systemEnabled = rawScope.any { it == "system" || it == "android" }
            hasSystemScope = systemEnabled
            appContext?.let { ctx ->
                UiPrefs.get(ctx).edit()
                    .putBoolean(UiPrefs.LAST_SYSTEM_SCOPE, systemEnabled)
                    .apply()
            }
            scope = rawScope
                .filter { it.isNotBlank() && it != "system" && it != "android" }
                .distinct()
                .sorted()

            val remote = prefs
            if (remote == null) {
                managedApps = emptyList()
                return
            }

            remote.edit()
                .putBoolean(PrefsKeys.SYSTEM_SERVER_ENABLED, systemEnabled)
                .apply()

            if (!remote.contains(PrefsKeys.MANAGED_APPS)) {
                if (scope.isNotEmpty()) {
                    remote.edit()
                        .putString(PrefsKeys.MANAGED_APPS, PrefsKeys.encodeManagedApps(scope))
                        .apply()
                }
                managedApps = scope
            } else {
                managedApps = PrefsKeys.decodeManagedApps(
                    remote.getString(PrefsKeys.MANAGED_APPS, null),
                )
            }
        }

        fun addManagedApp(appKey: String) {
            val remote = prefs ?: return
            val pkg = PrefsKeys.parsePackageName(appKey)
            if (pkg.isBlank() || pkg == "system" || pkg == "android") {
                return
            }
            if (appKey in managedApps) return

            val updated = (managedApps + appKey).distinct().sorted()
            val editor = remote.edit()
                .putString(PrefsKeys.MANAGED_APPS, PrefsKeys.encodeManagedApps(updated))
            if (!remote.contains(PrefsKeys.volumeKey(appKey))) {
                editor.putInt(PrefsKeys.volumeKey(appKey), PrefsKeys.DEFAULT_PERCENT)
            }
            if (!remote.contains(PrefsKeys.appEnabledKey(appKey))) {
                editor.putBoolean(PrefsKeys.appEnabledKey(appKey), true)
            }
            editor.apply()
            managedApps = updated
        }

        fun removeManagedApp(appKey: String) {
            val remote = prefs ?: return
            val updated = managedApps.filterNot { it == appKey }
            remote.edit()
                .putString(PrefsKeys.MANAGED_APPS, PrefsKeys.encodeManagedApps(updated))
                .apply()
            managedApps = updated
        }

        fun clearAppConfig(context: Context, appKey: String) {
            prefs?.edit()
                ?.remove(PrefsKeys.volumeKey(appKey))
                ?.remove(PrefsKeys.appEnabledKey(appKey))
                ?.remove(PrefsKeys.rememberKey(appKey))
                ?.remove(PrefsKeys.rememberedValueKey(appKey))
                ?.remove(PrefsKeys.backgroundReadKey(appKey))
                ?.remove(PrefsKeys.lockKey(appKey))
                ?.remove(PrefsKeys.restoreKey(appKey))
                ?.apply()
            RememberStore.remove(context, appKey)
            UiPrefs.get(context).edit()
                .remove(UiPrefs.cardExpandedKey(appKey))
                .apply()
        }

        fun requestScope(
            packageName: String,
            listener: XposedService.OnScopeEventListener,
        ) {
            val current = service
            if (current == null) {
                listener.onScopeRequestFailed("LSPosed 未连接")
                return
            }

            runCatching {
                current.requestScope(listOf(packageName), listener)
            }.onFailure {
                listener.onScopeRequestFailed(it.message ?: "作用域请求失败")
            }
        }

        fun removeScope(packageName: String) {
            val current = service ?: return
            runCatching {
                current.removeScope(listOf(packageName))
                refreshState()
            }
        }

        fun setLauncherVisible(context: Context, visible: Boolean) {
            // The manifest uses the com.thurscvc namespace for its
            // components, while applicationId is io.github.thurscvc.
            val component = ComponentName(
                context,
                "com.thurscvc.perappvolume.Launcher",
            )
            val state = if (visible) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }

            runCatching {
                context.packageManager.setComponentEnabledSetting(
                    component,
                    state,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}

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

    override fun onCreate() {
        super.onCreate()

        val hidden = UiPrefs.get(this).getBoolean(UiPrefs.HIDE_ICON, false)
        setLauncherVisible(this, !hidden)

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

        Handler(Looper.getMainLooper()).post {
            prefs = remote
            framework = info
            service = bound
            refreshState()
        }
    }

    override fun onServiceDied(bound: XposedService) {
        Handler(Looper.getMainLooper()).post {
            prefs = null
            framework = null
            service = null
            hasSystemScope = false
            scope = emptyList()
            managedApps = emptyList()
        }
    }

    companion object {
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
            val currentService = service
            val rawScope = if (currentService == null) {
                emptyList()
            } else {
                runCatching { currentService.scope }.getOrDefault(emptyList())
            }
            val systemEnabled = rawScope.any { it == "system" || it == "android" }
            hasSystemScope = systemEnabled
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

        fun addManagedApp(packageName: String) {
            val remote = prefs ?: return
            if (packageName.isBlank() || packageName == "system" || packageName == "android") {
                return
            }
            if (packageName in managedApps) return

            val updated = (managedApps + packageName).distinct().sorted()
            val editor = remote.edit()
                .putString(PrefsKeys.MANAGED_APPS, PrefsKeys.encodeManagedApps(updated))
            if (!remote.contains(PrefsKeys.volumeKey(packageName))) {
                editor.putInt(PrefsKeys.volumeKey(packageName), PrefsKeys.DEFAULT_PERCENT)
            }
            if (!remote.contains(PrefsKeys.appEnabledKey(packageName))) {
                editor.putBoolean(PrefsKeys.appEnabledKey(packageName), true)
            }
            editor.apply()
            managedApps = updated
        }

        fun removeManagedApp(packageName: String) {
            val remote = prefs ?: return
            val updated = managedApps.filterNot { it == packageName }
            remote.edit()
                .putString(PrefsKeys.MANAGED_APPS, PrefsKeys.encodeManagedApps(updated))
                .apply()
            managedApps = updated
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

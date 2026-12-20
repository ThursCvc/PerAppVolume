package com.thurscvc.perappvolume

import android.app.Activity
import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class ModuleMain : XposedModule() {

    @Volatile
    private var enabled = true

    @Volatile
    private var targetPercent = PrefsKeys.DEFAULT_PERCENT

    @Volatile
    private var restoreOnExit = false

    @Volatile
    private var activePackage: String? = null

    @Volatile
    private var savedVolume: Int? = null
    private var audioContext: Context? = null

    private var remotePrefs: SharedPreferences? = null
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var pendingApply = false

    private val hookInstalled = AtomicBoolean(false)
    private val inForeground = AtomicBoolean(false)
    private val isApplyingVolume = AtomicBoolean(false)
    private var hasLaunched = false
    private var internalTransitionUntil = 0L
    private var activeActivity: WeakReference<Activity>? = null
    private var rememberRunnable: Runnable? = null

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val leaveForeground = Runnable {
        inForeground.set(false)
        restoreOriginalVolume()
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        log(
            Log.INFO,
            TAG,
            "loaded in ${param.processName} uid=${Process.myUid()} user=${Process.myUserHandle()}",
        )
    }

    override fun onPackageReady(param: PackageReadyParam) {
        log(
            Log.INFO,
            TAG,
            "ready ${param.packageName} uid=${Process.myUid()} user=${Process.myUserHandle()}",
        )

        // Install hooks first: remote preferences may be unavailable in a
        // secondary user before the module UI has ever been opened there.
        runCatching { installHooks() }
            .onFailure {
                hookInstalled.set(false)
                log(Log.ERROR, TAG, "install hooks failed", it)
            }

        loadPrefs(param.packageName)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        runCatching {
            val listener = prefsListener
            if (listener != null) {
                remotePrefs?.unregisterOnSharedPreferenceChangeListener(listener)
            }
        }
        prefsListener = null
        pendingApply = false
        hasLaunched = false
        internalTransitionUntil = 0L
        isApplyingVolume.set(false)
        rememberRunnable?.let { handler.removeCallbacks(it) }
        rememberRunnable = null
        handler.removeCallbacks(leaveForeground)
        activeActivity = null
        audioContext = null
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        param.oldHookHandles.forEach { it.unhook() }
        hookInstalled.set(false)
        inForeground.set(false)
        isApplyingVolume.set(false)
        pendingApply = false
        hasLaunched = false
        internalTransitionUntil = 0L

        val packageName = param.processName.substringBefore(":")
        runCatching { installHooks() }
            .onFailure {
                hookInstalled.set(false)
                log(Log.ERROR, TAG, "install hooks after reload failed", it)
            }
        loadPrefs(packageName)
    }

    private fun installHooks() {
        if (!hookInstalled.compareAndSet(false, true)) return

        val activityClass = Activity::class.java
        val onResume = activityClass.getDeclaredMethod("onResume").apply {
            isAccessible = true
        }
        val onPause = activityClass.getDeclaredMethod("onPause").apply {
            isAccessible = true
        }
        val onStop = activityClass.getDeclaredMethod("onStop").apply {
            isAccessible = true
        }
        val onPostResume = activityClass.getDeclaredMethod("onPostResume").apply {
            isAccessible = true
        }

        val onStart = activityClass.getDeclaredMethod("onStart").apply {
            isAccessible = true
        }

        // Apply before the activity starts so media that begins playing in
        // onStart/onResume does not leak at the previous volume for a frame.
        hook(onStart).intercept { chain ->
            onActivityResumed(chain.thisObject as? Activity)
            chain.proceed()
        }

        hook(onResume).intercept { chain ->
            val result = chain.proceed()
            onActivityResumed(chain.thisObject as? Activity)
            result
        }

        // Some OEM activity subclasses do not pass through the expected
        // onResume hook. onPostResume is a cheap second entry point.
        hook(onPostResume).intercept { chain ->
            val result = chain.proceed()
            onActivityResumed(chain.thisObject as? Activity)
            result
        }

        hook(onPause).intercept { chain ->
            val activity = chain.thisObject as? Activity
            val result = chain.proceed()
            onActivityPaused(activity)
            result
        }

        // Track intra-app activity transitions so onPause does not restore
        // system volume when switching between activities in the same app.
        runCatching {
            val startActivityForResult = activityClass.getDeclaredMethod(
                "startActivityForResult",
                Intent::class.java,
                Int::class.javaPrimitiveType,
                Bundle::class.java,
            ).apply { isAccessible = true }
            hook(startActivityForResult).intercept { chain ->
                val activity = chain.thisObject as? Activity
                val intent = chain.getArg(0) as? Intent
                if (activity != null && isCurrentActivity(activity) && isInternalIntent(activity, intent)) {
                    markInternalTransition()
                }
                chain.proceed()
            }
        }

        runCatching {
            val finishMethod = activityClass.getDeclaredMethod("finish").apply {
                isAccessible = true
            }
            hook(finishMethod).intercept { chain ->
                val activity = chain.thisObject as? Activity
                if (activity != null && isCurrentActivity(activity) && !activity.isTaskRoot) {
                    markInternalTransition()
                }
                chain.proceed()
            }
        }

        // onStop is a second chance if ColorOS/HyperOS skips onPause or if an
        // assumed intra-app transition actually left the app.
        hook(onStop).intercept { chain ->
            val activity = chain.thisObject as? Activity
            val result = chain.proceed()
            if (activity != null &&
                !activity.isChangingConfigurations &&
                isCurrentActivity(activity)
            ) {
                cancelPendingRemember()
                internalTransitionUntil = 0L
                handler.removeCallbacks(leaveForeground)
                if (inForeground.getAndSet(false)) {
                    saveRememberedVolume(activity)
                    restoreOriginalVolume()
                }
            }
            result
        }

        // Screen wake can bring an already-resumed activity back to the
        // foreground without a fresh onResume. Re-apply only when returning
        // from background/screen-off, not when dismissing dialogs/shade.
        val onWindowFocusChanged = activityClass.getDeclaredMethod(
            "onWindowFocusChanged",
            Boolean::class.javaPrimitiveType,
        ).apply {
            isAccessible = true
        }
        hook(onWindowFocusChanged).intercept { chain ->
            val hasFocus = chain.getArg(0) as? Boolean == true
            val result = chain.proceed()
            val activity = chain.thisObject as? Activity
            if (activity != null) {
                if (hasFocus) {
                    activeActivity = WeakReference(activity)
                    internalTransitionUntil = 0L
                    if (inForeground.compareAndSet(false, true)) {
                        val readOnBackground = remotePrefs?.getBoolean(
                            PrefsKeys.backgroundReadKey(activity.packageName),
                            false,
                        ) == true
                        if (readOnBackground) {
                            applyVolume(activity)
                        }
                    }
                } else if (isCurrentActivity(activity) && !isScreenInteractive(activity)) {
                    cancelPendingRemember()
                    if (inForeground.getAndSet(false)) {
                        saveRememberedVolume(activity)
                    }
                }
            }
            result
        }

        // Some apps do not reliably deliver onPause before the process is
        // frozen. Also capture media volume changes made through the app itself.
        AudioManager::class.java.declaredMethods
            .filter {
                (it.name == "setStreamVolume" || it.name == "adjustStreamVolume") &&
                    it.parameterTypes.isNotEmpty() &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType
            }
            .forEach { method ->
                runCatching {
                    hook(method).intercept { chain ->
                        val result = chain.proceed()
                        val streamType = chain.getArg(0) as? Int
                        if (streamType == AudioManager.STREAM_MUSIC && !isApplyingVolume.get()) {
                            activeActivity?.get()?.let { scheduleRemember(it) }
                        }
                        result
                    }
                }
            }

        log(Log.INFO, TAG, "hooks installed in ${Process.myUserHandle()}")
    }

    private fun onActivityResumed(activity: Activity?) {
        if (activity == null) return

        activeActivity = WeakReference(activity)
        internalTransitionUntil = 0L
        handler.removeCallbacks(leaveForeground)
        val firstEntry = !hasLaunched
        hasLaunched = true
        if (!enabled) {
            inForeground.set(true)
            return
        }
        if (inForeground.compareAndSet(false, true)) {
            val readOnBackground = remotePrefs?.getBoolean(
                PrefsKeys.backgroundReadKey(activity.packageName),
                false,
            ) == true
            if (firstEntry || readOnBackground) {
                applyVolume(activity)
            }
        }
    }

    private fun onActivityPaused(activity: Activity?) {
        if (activity == null) return
        if (activity.isChangingConfigurations) return
        if (!isCurrentActivity(activity)) return

        cancelPendingRemember()
        handler.removeCallbacks(leaveForeground)

        if (SystemClock.elapsedRealtime() < internalTransitionUntil) {
            return
        }

        // Save before restoring so "remember" captures the user's volume rather
        // than the restored system volume.
        saveRememberedVolume(activity)
        // Restore synchronously on pause. ColorOS may freeze the process
        // immediately when the task is sent to recents, before a delayed
        // handler can run.
        leaveForeground.run()
    }

    private fun markInternalTransition() {
        internalTransitionUntil = SystemClock.elapsedRealtime() + INTERNAL_TRANSITION_WINDOW_MS
    }

    private fun isInternalIntent(activity: Activity, intent: Intent?): Boolean {
        if (intent == null) return false
        val pkg = activity.packageName
        intent.component?.packageName?.let { return it == pkg }
        intent.`package`?.let { return it == pkg }
        val resolved = runCatching {
            intent.resolveActivity(activity.packageManager)?.packageName
        }.getOrNull()
        return resolved == pkg
    }

    private fun isScreenInteractive(activity: Activity): Boolean {
        val power = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return power?.isInteractive ?: true
    }

    private fun cancelPendingRemember() {
        rememberRunnable?.let { handler.removeCallbacks(it) }
        rememberRunnable = null
    }

    private fun isCurrentActivity(activity: Activity): Boolean {
        val current = activeActivity?.get() ?: return true
        return current === activity
    }

    private fun scheduleRemember(activity: Activity) {
        cancelPendingRemember()
        val runnable = Runnable { saveRememberedVolume(activity) }
        rememberRunnable = runnable
        handler.postDelayed(runnable, 250L)
    }

    private fun saveRememberedVolume(activity: Activity) {
        if (isApplyingVolume.get()) return
        val prefs = remotePrefs ?: return
        if (!prefs.getBoolean(PrefsKeys.ENABLED, true)) return
        if (!prefs.getBoolean(PrefsKeys.appEnabledKey(activity.packageName), true)) return
        if (!prefs.getBoolean(PrefsKeys.rememberKey(activity.packageName), false)) {
            return
        }

        runCatching {
            val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return

            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val percent = (current * 100f / max).roundToInt().coerceIn(0, 100)
            // The target app can always write its own private preferences,
            // unlike the read-only RemotePreferences exposed to injected code.
            activity.getSharedPreferences(
                REMEMBER_STORE,
                Context.MODE_PRIVATE,
            ).edit()
                .putInt(activity.packageName, percent)
                .apply()

            val broadcast = Intent(RememberStore.ACTION)
                .setPackage(MODULE_PACKAGE)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra("package", activity.packageName)
                .putExtra("percent", percent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true)
                    .toBundle()
                activity.sendBroadcast(broadcast, null, options)
            } else {
                activity.sendBroadcast(broadcast)
            }
            log(
                Log.INFO,
                TAG,
                "${activity.packageName}: remembered ${percent}%",
            )
        }.onFailure {
            log(Log.ERROR, TAG, "failed to remember volume", it)
        }
    }

    private fun loadPrefs(packageName: String) {
        val percentKey = PrefsKeys.volumeKey(packageName)
        val appEnabledKey = PrefsKeys.appEnabledKey(packageName)
        val restoreKey = PrefsKeys.restoreKey(packageName)
        activePackage = packageName

        runCatching {
            val prefs = getRemotePreferences(PrefsKeys.GROUP)
            remotePrefs = prefs
            enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                prefs.getBoolean(appEnabledKey, true)
            restoreOnExit = prefs.getBoolean(restoreKey, false)
            targetPercent = prefs.getInt(percentKey, PrefsKeys.DEFAULT_PERCENT)
                .coerceIn(0, 100)

            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                when (key) {
                    PrefsKeys.ENABLED -> {
                        enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                            prefs.getBoolean(appEnabledKey, true)
                    }

                    appEnabledKey -> {
                        enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                            prefs.getBoolean(appEnabledKey, true)
                    }

                    restoreKey -> {
                        restoreOnExit = prefs.getBoolean(restoreKey, false)
                    }

                    percentKey -> {
                        targetPercent = prefs.getInt(percentKey, PrefsKeys.DEFAULT_PERCENT)
                            .coerceIn(0, 100)
                    }
                }
            }

            prefsListener = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)

            log(Log.INFO, TAG, "prefs $packageName = $targetPercent% enabled=$enabled")
            if (pendingApply || inForeground.get()) {
                activeActivity?.get()?.let { activity ->
                    pendingApply = false
                    applyVolume(activity)
                }
            }
        }.onFailure {
            remotePrefs = null
            enabled = true
            targetPercent = PrefsKeys.DEFAULT_PERCENT
            log(Log.ERROR, TAG, "remote prefs unavailable for $packageName", it)
        }
    }

    private fun applyVolume(activity: Activity) {
        try {
            // RemotePreferences listeners are not always delivered between
            // secondary-user processes. Re-read the current value on every
            // resume so slider changes take effect without restarting the app.
            val prefs = remotePrefs
            if (prefs == null) {
                pendingApply = true
                return
            }
            val key = PrefsKeys.volumeKey(activity.packageName)
            var effectivePercent = targetPercent
            targetPercent = prefs.getInt(key, PrefsKeys.DEFAULT_PERCENT).coerceIn(0, 100)
            restoreOnExit = prefs.getBoolean(
                PrefsKeys.restoreKey(activity.packageName),
                false,
            )
            enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                prefs.getBoolean(PrefsKeys.appEnabledKey(activity.packageName), true)

            val remember = prefs.getBoolean(
                PrefsKeys.rememberKey(activity.packageName),
                false,
            )
            val remembered = if (remember) {
                activity.getSharedPreferences(
                    REMEMBER_STORE,
                    Context.MODE_PRIVATE,
                ).getInt(activity.packageName, -1)
            } else {
                -1
            }
            effectivePercent = if (remember && remembered in 0..100) {
                remembered
            } else {
                targetPercent
            }

            if (!enabled) return

            val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return

            val target = (max * effectivePercent / 100f).roundToInt().coerceIn(0, max)
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

            audioContext = activity.applicationContext
            activePackage = activity.packageName

            // Capture the original volume on every first entry, even when
            // restore is still off. The user may enable it while the app is
            // already in the foreground.
            if (savedVolume == null) {
                savedVolume = current
            }

            if (current != target) {
                isApplyingVolume.set(true)
                try {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                } finally {
                    isApplyingVolume.set(false)
                }
                log(
                    Log.INFO,
                    TAG,
                    "${activity.packageName}: $current -> $target ($effectivePercent%)",
                )
            }
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "failed to change volume", t)
        }
    }

    private fun restoreOriginalVolume() {
        val packageName = activePackage
        val shouldRestore = if (packageName != null) {
            remotePrefs?.getBoolean(PrefsKeys.restoreKey(packageName), false)
                ?: restoreOnExit
        } else {
            restoreOnExit
        }
        if (!shouldRestore) {
            savedVolume = null
            audioContext = null
            return
        }

        val original = savedVolume ?: return
        val context = audioContext ?: return

        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return

            isApplyingVolume.set(true)
            try {
                audio.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    original.coerceIn(0, max),
                    0,
                )
            } finally {
                isApplyingVolume.set(false)
            }
            log(Log.INFO, TAG, "restored volume to $original")
        }.onFailure {
            log(Log.ERROR, TAG, "failed to restore volume", it)
        }

        savedVolume = null
        audioContext = null
    }

    companion object {
        private const val TAG = "PerAppVolume"
        private const val REMEMBER_STORE = "perappvolume_remembered"
        private const val MODULE_PACKAGE = "io.github.thurscvc.perappvolume"
        private const val INTERNAL_TRANSITION_WINDOW_MS = 1200L
    }
}

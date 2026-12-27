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
import android.os.HandlerThread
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
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Dual-mode LSPosed module:
 * - System framework mode (recommended): active when "system" is checked in
 *   LSPosed scope. Adjusts STREAM_MUSIC directly inside system_server with low
 *   latency and without requiring MODIFY_AUDIO_SETTINGS on target apps.
 * - App scope mode (fallback): active when "system" is NOT checked. Hooks
 *   selected target app processes directly.
 */
class ModuleMain : XposedModule() {

    private var remotePrefs: SharedPreferences? = null
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    // ---- System framework mode state ----
    @Volatile
    private var systemServerMode = false

    @Volatile
    private var systemClassLoader: ClassLoader? = null

    @Volatile
    private var systemContext: Context? = null

    @Volatile
    private var systemAudioManager: AudioManager? = null

    @Volatile
    private var lastForegroundPkg: String? = null

    @Volatile
    private var activeManagedPkg: String? = null

    @Volatile
    private var savedSystemVolume: Int? = null

    @Volatile
    private var lastPrefsAttemptMs = 0L

    @Volatile
    private var managedApps: Set<String> = emptySet()

    @Volatile
    private var hasManagedAppsKey = false

    @Volatile
    private var atmContextField: Field? = null

    @Volatile
    private var activityRecordPkgField: Field? = null

    @Volatile
    private var activityRecordAppField: Field? = null

    private val systemHookInstalled = AtomicBoolean(false)
    private val rememberedVolumes = ConcurrentHashMap<String, Int>()
    private val lastProcessTokens = ConcurrentHashMap<String, Int>()
    private var handlerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    // ---- App scope mode state ----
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
    private var pendingApply = false

    private val appHookInstalled = AtomicBoolean(false)
    private val inForeground = AtomicBoolean(false)
    private val isApplyingVolume = AtomicBoolean(false)
    private var hasLaunched = false
    private var internalTransitionUntil = 0L
    private var activeActivity: WeakReference<Activity>? = null
    private var rememberRunnable: Runnable? = null

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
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

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        systemServerMode = true
        systemClassLoader = param.classLoader
        log(Log.INFO, TAG, "system_server starting")
        ensureWorkerHandler()
        runCatching { installSystemServerHooks(param.classLoader) }
            .onFailure {
                systemHookInstalled.set(false)
                log(Log.ERROR, TAG, "install system_server hooks failed", it)
            }
        tryLoadSystemPrefs(force = true)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName == "android") return

        // If system framework mode is active, skip per-app hooking to avoid conflicts.
        val prefs = runCatching { getRemotePreferences(PrefsKeys.GROUP) }.getOrNull()
        if (prefs?.getBoolean(PrefsKeys.SYSTEM_SERVER_ENABLED, false) == true) {
            return
        }

        log(
            Log.INFO,
            TAG,
            "ready ${param.packageName} uid=${Process.myUid()} user=${Process.myUserHandle()}",
        )

        runCatching { installAppHooks() }
            .onFailure {
                appHookInstalled.set(false)
                log(Log.ERROR, TAG, "install app hooks failed", it)
            }

        loadAppPrefs(param.packageName, prefs)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        runCatching {
            val listener = prefsListener
            if (listener != null) {
                remotePrefs?.unregisterOnSharedPreferenceChangeListener(listener)
            }
        }
        prefsListener = null
        workerHandler?.removeCallbacksAndMessages(null)
        lastForegroundPkg = null
        activeManagedPkg = null
        savedSystemVolume = null
        lastProcessTokens.clear()

        pendingApply = false
        hasLaunched = false
        internalTransitionUntil = 0L
        isApplyingVolume.set(false)
        cancelPendingRemember()
        mainHandler.removeCallbacks(leaveForeground)
        activeActivity = null
        audioContext = null
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        param.oldHookHandles.forEach { it.unhook() }
        systemHookInstalled.set(false)
        appHookInstalled.set(false)
        inForeground.set(false)
        isApplyingVolume.set(false)
        pendingApply = false
        hasLaunched = false
        internalTransitionUntil = 0L

        if (systemServerMode) {
            val cl = systemClassLoader ?: return
            ensureWorkerHandler()
            runCatching { installSystemServerHooks(cl) }
                .onFailure {
                    systemHookInstalled.set(false)
                    log(Log.ERROR, TAG, "reinstall system_server hooks failed", it)
                }
            tryLoadSystemPrefs(force = true)
            return
        }

        val packageName = param.processName.substringBefore(":")
        val prefs = runCatching { getRemotePreferences(PrefsKeys.GROUP) }.getOrNull()
        if (prefs?.getBoolean(PrefsKeys.SYSTEM_SERVER_ENABLED, false) == true) {
            return
        }
        runCatching { installAppHooks() }
            .onFailure {
                appHookInstalled.set(false)
                log(Log.ERROR, TAG, "install app hooks after reload failed", it)
            }
        loadAppPrefs(packageName, prefs)
    }

    // ==================== System framework mode ====================

    private fun ensureWorkerHandler(): Handler {
        workerHandler?.let { return it }
        synchronized(this) {
            workerHandler?.let { return it }
            val thread = HandlerThread("PerAppVolumeSys", Process.THREAD_PRIORITY_URGENT_DISPLAY)
            thread.start()
            val created = Handler(thread.looper)
            handlerThread = thread
            workerHandler = created
            return created
        }
    }

    private fun installSystemServerHooks(classLoader: ClassLoader) {
        if (!systemHookInstalled.compareAndSet(false, true)) return

        var installedCount = 0

        val atmsClass = classLoader.loadClass("com.android.server.wm.ActivityTaskManagerService")
        atmsClass.declaredMethods
            .filter {
                it.name == "setLastResumedActivityUncheckLocked" && it.parameterTypes.isNotEmpty()
            }
            .forEach { method ->
                runCatching {
                    method.isAccessible = true
                    hook(method).intercept { chain ->
                        runCatching {
                            captureSystemContext(chain.thisObject)
                            dispatchActivityRecord(chain.getArg(0))
                        }
                        chain.proceed()
                    }
                    installedCount++
                }
            }

        runCatching {
            val tfClass = classLoader.loadClass("com.android.server.wm.TaskFragment")
            tfClass.declaredMethods
                .filter {
                    it.name == "setResumedActivity" && it.parameterTypes.isNotEmpty()
                }
                .forEach { method ->
                    runCatching {
                        method.isAccessible = true
                        hook(method).intercept { chain ->
                            runCatching {
                                dispatchActivityRecord(chain.getArg(0))
                            }
                            chain.proceed()
                        }
                        installedCount++
                    }
                }
        }

        if (installedCount == 0) {
            systemHookInstalled.set(false)
            log(Log.ERROR, TAG, "no system_server resume hooks installed")
            return
        }

        log(Log.INFO, TAG, "system hooks installed ($installedCount method(s))")
    }

    private fun dispatchActivityRecord(record: Any?) {
        val pkg = extractActivityPackage(record) ?: return
        if (pkg.isBlank() || pkg in IGNORED_SYSTEM_PACKAGES) return
        val processToken = extractProcessToken(record)
        val prevPkg = lastForegroundPkg
        val prevToken = if (processToken != 0) lastProcessTokens[pkg] else null
        val isNewProcess = processToken != 0 && prevToken != null && prevToken != processToken

        if (pkg != prevPkg || isNewProcess) {
            lastForegroundPkg = pkg
            workerHandler?.postAtFrontOfQueue {
                handleForegroundChanged(pkg, processToken)
            }
        }
    }

    private fun captureSystemContext(atmsInstance: Any?) {
        if (systemContext != null || atmsInstance == null) return
        var field = atmContextField
        if (field == null) {
            field = findField(atmsInstance.javaClass, "mContext") ?: return
            field.isAccessible = true
            atmContextField = field
        }
        val ctx = field.get(atmsInstance) as? Context ?: return
        val appCtx = ctx.applicationContext ?: ctx
        systemContext = appCtx
        if (systemAudioManager == null) {
            systemAudioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        }
    }

    private fun extractActivityPackage(activityRecord: Any?): String? {
        if (activityRecord == null) return null
        var field = activityRecordPkgField
        if (field == null) {
            field = findField(activityRecord.javaClass, "packageName") ?: return null
            field.isAccessible = true
            activityRecordPkgField = field
        }
        return field.get(activityRecord) as? String
    }

    private fun extractProcessToken(activityRecord: Any?): Int {
        if (activityRecord == null) return 0
        var field = activityRecordAppField
        if (field == null) {
            field = findField(activityRecord.javaClass, "app") ?: return 0
            field.isAccessible = true
            activityRecordAppField = field
        }
        val appProcess = runCatching { field.get(activityRecord) }.getOrNull() ?: return 0
        return System.identityHashCode(appProcess)
    }

    private fun findField(startClass: Class<*>, name: String): Field? {
        var current: Class<*>? = startClass
        while (current != null) {
            runCatching { return current.getDeclaredField(name) }
            current = current.superclass
        }
        return null
    }

    private fun tryLoadSystemPrefs(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPrefsAttemptMs < PREFS_RETRY_INTERVAL_MS) return
        lastPrefsAttemptMs = now

        runCatching {
            val prefs = getRemotePreferences(PrefsKeys.GROUP)
            remotePrefs = prefs
            syncManagedApps(prefs)

            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null) return@OnSharedPreferenceChangeListener
                when {
                    key == PrefsKeys.MANAGED_APPS -> syncManagedApps(prefs)

                    key.startsWith("volume_") -> {
                        val pkg = key.removePrefix("volume_")
                        rememberedVolumes.remove(pkg)
                        lastProcessTokens.remove(pkg)
                    }

                    key.startsWith("remember_") -> {
                        val pkg = key.removePrefix("remember_")
                        if (!prefs.getBoolean(key, false)) {
                            rememberedVolumes.remove(pkg)
                        }
                        lastProcessTokens.remove(pkg)
                    }

                    key.startsWith("remembered_value_") -> {
                        val pkg = key.removePrefix("remembered_value_")
                        val value = prefs.getInt(key, -1)
                        if (value in 0..100) {
                            rememberedVolumes[pkg] = value
                        } else {
                            rememberedVolumes.remove(pkg)
                        }
                    }

                    key.startsWith("app_enabled_") -> {
                        lastProcessTokens.remove(key.removePrefix("app_enabled_"))
                    }
                }
            }
            prefsListener = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)
            log(Log.INFO, TAG, "system prefs connected (managed=${managedApps.size})")
        }.onFailure {
            if (force) {
                log(Log.WARN, TAG, "system prefs not ready yet", it)
            }
        }
    }

    private fun syncManagedApps(prefs: SharedPreferences) {
        if (prefs.contains(PrefsKeys.MANAGED_APPS)) {
            hasManagedAppsKey = true
            managedApps = PrefsKeys.decodeManagedApps(
                prefs.getString(PrefsKeys.MANAGED_APPS, null),
            ).toSet()
        } else {
            hasManagedAppsKey = false
            managedApps = emptySet()
        }
    }

    private fun handleForegroundChanged(newPkg: String, processToken: Int) {
        runCatching {
            if (remotePrefs == null) {
                tryLoadSystemPrefs(force = false)
            }
            val prefs = remotePrefs ?: return
            val ctx = systemContext ?: return
            val audio = systemAudioManager
                ?: (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                    ?.also { systemAudioManager = it }
                ?: return

            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return

            val globalEnabled = prefs.getBoolean(PrefsKeys.ENABLED, true)
            val prevActive = activeManagedPkg

            if (prevActive != null && prevActive != newPkg && globalEnabled) {
                val prevEnabled = prefs.getBoolean(PrefsKeys.appEnabledKey(prevActive), true)
                val prevRemember = prefs.getBoolean(PrefsKeys.rememberKey(prevActive), false)
                if (prevEnabled && prevRemember) {
                    val leavingVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val leavingPercent = (leavingVol * 100f / max).roundToInt().coerceIn(0, 100)
                    rememberedVolumes[prevActive] = leavingPercent
                    sendRememberBroadcast(ctx, prevActive, leavingPercent)
                }
            }

            val isManaged = if (hasManagedAppsKey) {
                newPkg in managedApps
            } else {
                prefs.contains(PrefsKeys.volumeKey(newPkg)) ||
                    prefs.contains(PrefsKeys.rememberKey(newPkg)) ||
                    prefs.contains(PrefsKeys.appEnabledKey(newPkg))
            }
            val appEnabled = globalEnabled &&
                isManaged &&
                prefs.getBoolean(PrefsKeys.appEnabledKey(newPkg), true)

            if (appEnabled) {
                val remember = prefs.getBoolean(PrefsKeys.rememberKey(newPkg), false)
                val readOnBackground = prefs.getBoolean(PrefsKeys.backgroundReadKey(newPkg), false)
                val restoreOnExit = prefs.getBoolean(PrefsKeys.restoreKey(newPkg), false)

                val previousToken = if (processToken != 0) {
                    lastProcessTokens.put(newPkg, processToken)
                } else {
                    lastProcessTokens[newPkg]
                }
                val isColdStart = previousToken == null ||
                    (processToken != 0 && previousToken != processToken)

                val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (savedSystemVolume == null) {
                    savedSystemVolume = current
                }
                activeManagedPkg = newPkg

                val shouldApply = isColdStart || readOnBackground || remember || restoreOnExit
                if (shouldApply) {
                    val remembered = if (remember) {
                        rememberedVolumes[newPkg]
                            ?: prefs.getInt(PrefsKeys.rememberedValueKey(newPkg), -1)
                    } else {
                        -1
                    }
                    val effectivePercent = if (remember && remembered in 0..100) {
                        remembered
                    } else {
                        prefs.getInt(PrefsKeys.volumeKey(newPkg), PrefsKeys.DEFAULT_PERCENT)
                            .coerceIn(0, 100)
                    }

                    val target = (max * effectivePercent / 100f).roundToInt().coerceIn(0, max)
                    if (current != target) {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                        val after = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        log(
                            Log.INFO,
                            TAG,
                            "[sys] $newPkg: $current -> $target (after=$after, $effectivePercent%, cold=$isColdStart)",
                        )
                    }
                }
            } else if (prevActive != null) {
                val shouldRestore = prefs.getBoolean(PrefsKeys.restoreKey(prevActive), false)
                val original = savedSystemVolume
                if (shouldRestore && original != null) {
                    val clamped = original.coerceIn(0, max)
                    val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (current != clamped) {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
                        log(Log.INFO, TAG, "[sys] restored $prevActive: $current -> $clamped")
                    }
                }
                savedSystemVolume = null
                activeManagedPkg = null
            }
        }.onFailure {
            log(Log.ERROR, TAG, "foreground handling failed for $newPkg", it)
        }
    }

    // ==================== App scope mode ====================

    private fun installAppHooks() {
        if (!appHookInstalled.compareAndSet(false, true)) return

        val activityClass = Activity::class.java
        val onStart = activityClass.getDeclaredMethod("onStart").apply { isAccessible = true }
        val onResume = activityClass.getDeclaredMethod("onResume").apply { isAccessible = true }
        val onPostResume = activityClass.getDeclaredMethod("onPostResume").apply { isAccessible = true }
        val onPause = activityClass.getDeclaredMethod("onPause").apply { isAccessible = true }
        val onStop = activityClass.getDeclaredMethod("onStop").apply { isAccessible = true }

        hook(onStart).intercept { chain ->
            onActivityResumed(chain.thisObject as? Activity)
            chain.proceed()
        }

        hook(onResume).intercept { chain ->
            val result = chain.proceed()
            onActivityResumed(chain.thisObject as? Activity)
            result
        }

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
            val finishMethod = activityClass.getDeclaredMethod("finish").apply { isAccessible = true }
            hook(finishMethod).intercept { chain ->
                val activity = chain.thisObject as? Activity
                if (activity != null && isCurrentActivity(activity) && !activity.isTaskRoot) {
                    markInternalTransition()
                }
                chain.proceed()
            }
        }

        hook(onStop).intercept { chain ->
            val activity = chain.thisObject as? Activity
            val result = chain.proceed()
            if (activity != null && !activity.isChangingConfigurations && isCurrentActivity(activity)) {
                cancelPendingRemember()
                internalTransitionUntil = 0L
                mainHandler.removeCallbacks(leaveForeground)
                if (inForeground.getAndSet(false)) {
                    saveRememberedVolume(activity)
                    restoreOriginalVolume()
                }
            }
            result
        }

        val onWindowFocusChanged = activityClass.getDeclaredMethod(
            "onWindowFocusChanged",
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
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

        log(Log.INFO, TAG, "app hooks installed in ${Process.myUserHandle()}")
    }

    private fun onActivityResumed(activity: Activity?) {
        if (activity == null) return

        activeActivity = WeakReference(activity)
        internalTransitionUntil = 0L
        mainHandler.removeCallbacks(leaveForeground)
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
        mainHandler.removeCallbacks(leaveForeground)

        if (SystemClock.elapsedRealtime() < internalTransitionUntil) {
            return
        }

        saveRememberedVolume(activity)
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
        rememberRunnable?.let { mainHandler.removeCallbacks(it) }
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
        mainHandler.postDelayed(runnable, 250L)
    }

    private fun saveRememberedVolume(activity: Activity) {
        if (isApplyingVolume.get()) return
        val prefs = remotePrefs ?: return
        if (!prefs.getBoolean(PrefsKeys.ENABLED, true)) return
        if (!prefs.getBoolean(PrefsKeys.appEnabledKey(activity.packageName), true)) return
        if (!prefs.getBoolean(PrefsKeys.rememberKey(activity.packageName), false)) return

        runCatching {
            val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return

            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val percent = (current * 100f / max).roundToInt().coerceIn(0, 100)
            activity.getSharedPreferences(REMEMBER_STORE, Context.MODE_PRIVATE)
                .edit()
                .putInt(activity.packageName, percent)
                .apply()

            sendRememberBroadcast(activity, activity.packageName, percent)
            log(Log.INFO, TAG, "${activity.packageName}: remembered ${percent}%")
        }.onFailure {
            log(Log.ERROR, TAG, "failed to remember volume", it)
        }
    }

    private fun loadAppPrefs(packageName: String, preloaded: SharedPreferences?) {
        val percentKey = PrefsKeys.volumeKey(packageName)
        val appEnabledKey = PrefsKeys.appEnabledKey(packageName)
        val restoreKey = PrefsKeys.restoreKey(packageName)
        activePackage = packageName

        runCatching {
            val prefs = preloaded ?: getRemotePreferences(PrefsKeys.GROUP)
            remotePrefs = prefs
            enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                prefs.getBoolean(appEnabledKey, true)
            restoreOnExit = prefs.getBoolean(restoreKey, false)
            targetPercent = prefs.getInt(percentKey, PrefsKeys.DEFAULT_PERCENT).coerceIn(0, 100)

            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                when (key) {
                    PrefsKeys.ENABLED, appEnabledKey -> {
                        enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                            prefs.getBoolean(appEnabledKey, true)
                    }

                    restoreKey -> restoreOnExit = prefs.getBoolean(restoreKey, false)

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
            val prefs = remotePrefs
            if (prefs == null) {
                pendingApply = true
                return
            }
            if (prefs.getBoolean(PrefsKeys.SYSTEM_SERVER_ENABLED, false)) return

            val key = PrefsKeys.volumeKey(activity.packageName)
            targetPercent = prefs.getInt(key, PrefsKeys.DEFAULT_PERCENT).coerceIn(0, 100)
            restoreOnExit = prefs.getBoolean(PrefsKeys.restoreKey(activity.packageName), false)
            enabled = prefs.getBoolean(PrefsKeys.ENABLED, true) &&
                prefs.getBoolean(PrefsKeys.appEnabledKey(activity.packageName), true)

            val remember = prefs.getBoolean(PrefsKeys.rememberKey(activity.packageName), false)
            val remembered = if (remember) {
                activity.getSharedPreferences(REMEMBER_STORE, Context.MODE_PRIVATE)
                    .getInt(activity.packageName, -1)
            } else {
                -1
            }
            val effectivePercent = if (remember && remembered in 0..100) {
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
                log(Log.INFO, TAG, "${activity.packageName}: $current -> $target ($effectivePercent%)")
            }
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "failed to change volume", t)
        }
    }

    private fun restoreOriginalVolume() {
        if (remotePrefs?.getBoolean(PrefsKeys.SYSTEM_SERVER_ENABLED, false) == true) {
            savedVolume = null
            audioContext = null
            return
        }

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
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, original.coerceIn(0, max), 0)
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

    private fun sendRememberBroadcast(context: Context, packageName: String, percent: Int) {
        runCatching {
            val broadcast = Intent(RememberStore.ACTION)
                .setPackage(MODULE_PACKAGE)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra("package", packageName)
                .putExtra("percent", percent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true)
                    .toBundle()
                context.sendBroadcast(broadcast, null, options)
            } else {
                context.sendBroadcast(broadcast)
            }
        }
    }

    companion object {
        private const val TAG = "PerAppVolume"
        private const val REMEMBER_STORE = "perappvolume_remembered"
        private const val MODULE_PACKAGE = "io.github.thurscvc.perappvolume"
        private const val INTERNAL_TRANSITION_WINDOW_MS = 1200L
        private const val PREFS_RETRY_INTERVAL_MS = 5000L
        private val IGNORED_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )
    }
}

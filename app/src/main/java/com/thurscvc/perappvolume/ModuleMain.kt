package com.thurscvc.perappvolume

import android.app.Activity
import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.ResultReceiver
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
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
    private var activeManagedUid: Int = -1

    @Volatile
    private var savedSystemVolume: Int? = null

    @Volatile
    private var appLockedMusicIndex: Int = -1

    @Volatile
    private var globalLockActive: Boolean = false

    @Volatile
    private var globalPerAppPriority: Boolean = true

    @Volatile
    private var globalLockedMusicIndex: Int = -1

    @Volatile
    private var globalLockedRingIndex: Int = -1

    @Volatile
    private var globalLockedNotificationIndex: Int = -1

    @Volatile
    private var globalLockedAlarmIndex: Int = -1

    @Volatile
    private var pendingExit: PendingExit? = null

    private val isApplyingSystemVolume = ThreadLocal<Boolean>()
    private var audioPlaybackCallback: AudioManager.AudioPlaybackCallback? = null
    private var pendingExitCheckRunnable: Runnable? = null
    private var cfgMethodsResolved = false
    private var cfgClientUidMethod: Method? = null
    private var cfgPlayerStateMethod: Method? = null
    private var cfgIsActiveMethod: Method? = null

    private data class PendingExit(
        val appKey: String,
        val targetUid: Int,
        val restoreVolume: Int,
        val createdAtMs: Long,
        var silenceDetectedAtMs: Long = 0L,
        var bufferDrainChecks: Int = 0,
    )

    private data class PlaybackSnapshot(
        val exitingAppPlaying: Boolean,
        val otherAppPlaying: Boolean,
        val musicOutputActive: Boolean,
    )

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

    @Volatile
    private var activityRecordUserIdField: Field? = null

    @Volatile
    private var activityRecordInfoField: Field? = null

    private val systemHookInstalled = AtomicBoolean(false)
    private val subspaceReceiverRegistered = AtomicBoolean(false)
    private var subspaceReceiver: BroadcastReceiver? = null
    private val bridgeExecutor by lazy { Executors.newSingleThreadExecutor() }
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
        runCatching {
            val receiver = subspaceReceiver
            if (receiver != null) {
                systemContext?.unregisterReceiver(receiver)
            }
        }
        subspaceReceiver = null
        subspaceReceiverRegistered.set(false)
        runCatching {
            val cb = audioPlaybackCallback
            if (cb != null) {
                systemAudioManager?.unregisterAudioPlaybackCallback(cb)
            }
        }
        audioPlaybackCallback = null
        pendingExitCheckRunnable = null
        pendingExit = null
        workerHandler?.removeCallbacksAndMessages(null)
        lastForegroundPkg = null
        activeManagedPkg = null
        activeManagedUid = -1
        savedSystemVolume = null
        appLockedMusicIndex = -1
        globalLockActive = false
        globalLockedMusicIndex = -1
        globalLockedRingIndex = -1
        globalLockedNotificationIndex = -1
        globalLockedAlarmIndex = -1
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

        val audioHookCount = installAudioLockHooks(classLoader)
        log(Log.INFO, TAG, "system hooks installed ($installedCount resume, $audioHookCount audio)")
    }

    private fun installAudioLockHooks(classLoader: ClassLoader): Int {
        var count = 0
        runCatching {
            val audioServiceClass = classLoader.loadClass("com.android.server.audio.AudioService")
            val setMethods = setOf(
                "setStreamVolume",
                "setStreamVolumeWithAttribution",
                "setStreamVolumeForDevice",
            )
            val adjustMethods = setOf(
                "adjustStreamVolume",
                "adjustStreamVolumeWithAttribution",
                "adjustStreamVolumeForUid",
            )

            audioServiceClass.declaredMethods
                .filter {
                    it.name in setMethods &&
                        it.parameterTypes.size >= 2 &&
                        it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                        it.parameterTypes[1] == Int::class.javaPrimitiveType
                }
                .forEach { method ->
                    runCatching {
                        method.isAccessible = true
                        hook(method).intercept { chain ->
                            if (isApplyingSystemVolume.get() != true) {
                                val streamType = runCatching { chain.getArg(0) as? Int }.getOrNull()
                                if (streamType != null) {
                                    val target = getEffectiveLockedTarget(streamType)
                                    if (target >= 0) {
                                        val requested = runCatching { chain.getArg(1) as? Int }.getOrNull()
                                        if (requested != null && requested != target) {
                                            val args = chain.args.toTypedArray()
                                            args[1] = target
                                            return@intercept chain.proceed(args)
                                        }
                                    } else if (streamType == AudioManager.STREAM_MUSIC && pendingExit != null) {
                                        onManualMusicVolumeChangeDuringExit()
                                    }
                                }
                            }
                            chain.proceed()
                        }
                        count++
                    }
                }

            audioServiceClass.declaredMethods
                .filter {
                    it.name in adjustMethods &&
                        it.parameterTypes.size >= 2 &&
                        it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                        it.parameterTypes[1] == Int::class.javaPrimitiveType
                }
                .forEach { method ->
                    runCatching {
                        method.isAccessible = true
                        hook(method).intercept { chain ->
                            if (isApplyingSystemVolume.get() != true) {
                                val streamType = runCatching { chain.getArg(0) as? Int }.getOrNull()
                                if (streamType != null) {
                                    val direction = runCatching { chain.getArg(1) as? Int }.getOrNull()
                                    val target = getEffectiveLockedTarget(streamType)
                                    if (target >= 0) {
                                        if (direction != null && direction != AudioManager.ADJUST_SAME) {
                                            val args = chain.args.toTypedArray()
                                            args[1] = AudioManager.ADJUST_SAME
                                            enforceLockedStreamVolumeAsync(streamType, target)
                                            return@intercept chain.proceed(args)
                                        }
                                    } else if (
                                        streamType == AudioManager.STREAM_MUSIC &&
                                        pendingExit != null &&
                                        direction != null &&
                                        direction != AudioManager.ADJUST_SAME
                                    ) {
                                        onManualMusicVolumeChangeDuringExit()
                                    }
                                }
                            }
                            chain.proceed()
                        }
                        count++
                    }
                }
        }.onFailure {
            log(Log.WARN, TAG, "audio lock hooks unavailable on this system", it)
        }
        return count
    }

    private fun getEffectiveLockedTarget(streamType: Int): Int {
        if (streamType == AudioManager.STREAM_MUSIC) {
            if (globalLockActive && !globalPerAppPriority && globalLockedMusicIndex >= 0) {
                return globalLockedMusicIndex
            }
            if (appLockedMusicIndex >= 0) {
                return appLockedMusicIndex
            }
            if (activeManagedPkg != null && globalPerAppPriority) {
                return -1
            }
            if (globalLockActive && globalLockedMusicIndex >= 0) {
                return globalLockedMusicIndex
            }
            return -1
        }
        if (!globalLockActive) return -1
        return when (streamType) {
            AudioManager.STREAM_RING -> globalLockedRingIndex
            AudioManager.STREAM_NOTIFICATION -> globalLockedNotificationIndex
            AudioManager.STREAM_ALARM -> globalLockedAlarmIndex
            else -> -1
        }
    }

    private fun setSystemStreamVolume(audio: AudioManager, streamType: Int, target: Int) {
        isApplyingSystemVolume.set(true)
        try {
            audio.setStreamVolume(streamType, target, 0)
        } finally {
            isApplyingSystemVolume.set(false)
        }
    }

    private fun setSystemMusicVolume(audio: AudioManager, target: Int) {
        setSystemStreamVolume(audio, AudioManager.STREAM_MUSIC, target)
    }

    private fun enforceLockedStreamVolumeAsync(streamType: Int, expectedTarget: Int) {
        workerHandler?.post {
            if (getEffectiveLockedTarget(streamType) != expectedTarget) return@post
            runCatching {
                val audio = systemAudioManager
                    ?: (systemContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                        ?.also { systemAudioManager = it }
                    ?: return@post
                val min = runCatching { audio.getStreamMinVolume(streamType) }.getOrDefault(0)
                val max = audio.getStreamMaxVolume(streamType)
                if (max <= 0) return@post
                val clamped = expectedTarget.coerceIn(min, max)
                if (audio.getStreamVolume(streamType) != clamped) {
                    setSystemStreamVolume(audio, streamType, clamped)
                }
            }
        }
    }

    private fun computeStreamIndex(audio: AudioManager, streamType: Int, percent: Int): Int {
        val min = runCatching { audio.getStreamMinVolume(streamType) }.getOrDefault(0)
        val max = audio.getStreamMaxVolume(streamType)
        if (max <= 0) return -1
        return (max * percent.coerceIn(0, 100) / 100f).roundToInt().coerceIn(min, max)
    }

    private fun refreshGlobalLockState(prefs: SharedPreferences, applyNow: Boolean) {
        val lockEnabled = prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_ENABLED, false)
        val perAppPriority = prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_PER_APP_PRIORITY, true)
        globalPerAppPriority = perAppPriority

        if (!lockEnabled) {
            globalLockActive = false
            globalLockedMusicIndex = -1
            globalLockedRingIndex = -1
            globalLockedNotificationIndex = -1
            globalLockedAlarmIndex = -1
            return
        }

        val percent = prefs.getInt(PrefsKeys.GLOBAL_LOCK_PERCENT, PrefsKeys.DEFAULT_PERCENT)
            .coerceIn(0, 100)
        val lockMedia = prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_MEDIA, true)
        val lockRing = prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_RING, false)
        val lockNotif = prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_NOTIFICATION, false)
        val lockAlarm = prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_ALARM, false)

        workerHandler?.post {
            runCatching {
                val audio = systemAudioManager
                    ?: (systemContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                        ?.also { systemAudioManager = it }
                    ?: return@post

                val mediaIdx = if (lockMedia) computeStreamIndex(audio, AudioManager.STREAM_MUSIC, percent) else -1
                val ringIdx = if (lockRing) computeStreamIndex(audio, AudioManager.STREAM_RING, percent) else -1
                val notifIdx = if (lockNotif) computeStreamIndex(audio, AudioManager.STREAM_NOTIFICATION, percent) else -1
                val alarmIdx = if (lockAlarm) computeStreamIndex(audio, AudioManager.STREAM_ALARM, percent) else -1

                globalLockedMusicIndex = mediaIdx
                globalLockedRingIndex = ringIdx
                globalLockedNotificationIndex = notifIdx
                globalLockedAlarmIndex = alarmIdx
                globalLockActive = mediaIdx >= 0 || ringIdx >= 0 || notifIdx >= 0 || alarmIdx >= 0

                if (applyNow && globalLockActive) {
                    val allowMediaApply = mediaIdx >= 0 &&
                        (!perAppPriority || activeManagedPkg == null)
                    if (allowMediaApply) {
                        runCatching {
                            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != mediaIdx) {
                                setSystemStreamVolume(audio, AudioManager.STREAM_MUSIC, mediaIdx)
                            }
                        }
                    }
                    if (ringIdx >= 0) {
                        runCatching {
                            if (audio.getStreamVolume(AudioManager.STREAM_RING) != ringIdx) {
                                setSystemStreamVolume(audio, AudioManager.STREAM_RING, ringIdx)
                            }
                        }
                    }
                    if (notifIdx >= 0) {
                        runCatching {
                            if (audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) != notifIdx) {
                                setSystemStreamVolume(audio, AudioManager.STREAM_NOTIFICATION, notifIdx)
                            }
                        }
                    }
                    if (alarmIdx >= 0) {
                        runCatching {
                            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) != alarmIdx) {
                                setSystemStreamVolume(audio, AudioManager.STREAM_ALARM, alarmIdx)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun refreshActiveLockState(prefs: SharedPreferences) {
        val active = activeManagedPkg
        if (active == null) {
            appLockedMusicIndex = -1
            return
        }
        val isManaged = if (hasManagedAppsKey) active in managedApps else true
        val appEnabled = isManaged &&
            prefs.getBoolean(PrefsKeys.appEnabledKey(active), true)
        val lockEnabled = appEnabled && prefs.getBoolean(PrefsKeys.lockKey(active), false)
        if (!lockEnabled) {
            appLockedMusicIndex = -1
            return
        }
        workerHandler?.post {
            runCatching {
                if (activeManagedPkg != active) return@post
                val audio = systemAudioManager
                    ?: (systemContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                        ?.also { systemAudioManager = it }
                    ?: return@post
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (max <= 0) return@post
                val percent = prefs.getInt(PrefsKeys.volumeKey(active), PrefsKeys.DEFAULT_PERCENT)
                    .coerceIn(0, 100)
                val target = (max * percent / 100f).roundToInt().coerceIn(0, max)
                appLockedMusicIndex = target
                val effective = getEffectiveLockedTarget(AudioManager.STREAM_MUSIC)
                if (effective >= 0 && audio.getStreamVolume(AudioManager.STREAM_MUSIC) != effective) {
                    setSystemMusicVolume(audio, effective)
                }
            }
        }
    }

    private fun dispatchActivityRecord(record: Any?) {
        val pkg = extractActivityPackage(record) ?: return
        if (pkg.isBlank() || pkg in IGNORED_SYSTEM_PACKAGES) return
        val userId = extractActivityUserId(record)
        val appUid = extractActivityUid(record)
        val appKey = PrefsKeys.appKey(pkg, userId)
        val processToken = extractProcessToken(record)
        val prevKey = lastForegroundPkg
        val prevToken = if (processToken != 0) lastProcessTokens[appKey] else null
        val isNewProcess = processToken != 0 && prevToken != null && prevToken != processToken

        if (appKey != prevKey || isNewProcess) {
            lastForegroundPkg = appKey
            workerHandler?.postAtFrontOfQueue {
                handleForegroundChanged(appKey, processToken, appUid)
            }
        }
    }

    private fun extractActivityUid(activityRecord: Any?): Int {
        if (activityRecord == null) return -1
        var infoField = activityRecordInfoField
        if (infoField == null) {
            infoField = findField(activityRecord.javaClass, "info")
            infoField?.isAccessible = true
            activityRecordInfoField = infoField
        }
        val activityInfo = runCatching { infoField?.get(activityRecord) }.getOrNull() as? ActivityInfo
        return activityInfo?.applicationInfo?.uid ?: -1
    }

    private fun resolveAppUid(ctx: Context, appKey: String): Int {
        val userId = PrefsKeys.parseUserId(appKey)
        val pkg = PrefsKeys.parsePackageName(appKey)
        if (userId == 0) {
            return runCatching { ctx.packageManager.getPackageUid(pkg, 0) }.getOrDefault(-1)
        }
        val fromUserCtx = runCatching {
            createUserContext(ctx, userId)?.packageManager?.getApplicationInfo(
                pkg,
                PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
            )?.uid
        }.getOrNull()
        if (fromUserCtx != null && fromUserCtx > 0) return fromUserCtx
        val baseUid = runCatching { ctx.packageManager.getPackageUid(pkg, 0) }.getOrDefault(-1)
        return if (baseUid >= 0) userId * 100000 + (baseUid % 100000) else -1
    }

    private fun ensureAudioPlaybackCallback(audio: AudioManager) {
        if (audioPlaybackCallback != null) return
        val handler = ensureWorkerHandler()
        runCatching {
            val cb = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                    if (pendingExit != null) {
                        evaluatePendingExit()
                    }
                }
            }
            audio.registerAudioPlaybackCallback(cb, handler)
            audioPlaybackCallback = cb
        }.onFailure {
            log(Log.WARN, TAG, "failed to register AudioPlaybackCallback", it)
        }
    }

    private fun resolvePlaybackConfigMethods() {
        if (cfgMethodsResolved) return
        cfgMethodsResolved = true
        val cls = AudioPlaybackConfiguration::class.java
        cfgClientUidMethod = runCatching { cls.getMethod("getClientUid") }.getOrNull()
        cfgPlayerStateMethod = runCatching { cls.getMethod("getPlayerState") }.getOrNull()
        cfgIsActiveMethod = runCatching { cls.getMethod("isActive") }.getOrNull()
    }

    private fun isMediaUsage(usage: Int): Boolean =
        usage == AudioAttributes.USAGE_MEDIA ||
            usage == AudioAttributes.USAGE_GAME ||
            usage == AudioAttributes.USAGE_UNKNOWN

    private fun inspectMediaPlayback(audio: AudioManager, targetUid: Int): PlaybackSnapshot {
        resolvePlaybackConfigMethods()
        val configs = runCatching { audio.activePlaybackConfigurations }.getOrNull().orEmpty()
        var exitingPlaying = false
        var otherPlaying = false

        val uidMethod = cfgClientUidMethod
        val stateMethod = cfgPlayerStateMethod
        val activeMethod = cfgIsActiveMethod

        if (uidMethod != null && (stateMethod != null || activeMethod != null) && targetUid > 0) {
            for (cfg in configs) {
                val usage = runCatching { cfg.audioAttributes.usage }.getOrDefault(AudioAttributes.USAGE_UNKNOWN)
                if (!isMediaUsage(usage)) continue
                val isPlaying = runCatching {
                    when {
                        activeMethod != null -> activeMethod.invoke(cfg) as? Boolean == true
                        stateMethod != null -> (stateMethod.invoke(cfg) as? Int) == PLAYER_STATE_STARTED
                        else -> false
                    }
                }.getOrDefault(false)
                if (!isPlaying) continue
                val clientUid = runCatching { uidMethod.invoke(cfg) as? Int }.getOrNull() ?: -1
                if (clientUid == targetUid) {
                    exitingPlaying = true
                } else if (clientUid > 0) {
                    otherPlaying = true
                }
            }
        }

        val musicActive = runCatching { audio.isMusicActive }.getOrDefault(false)
        return PlaybackSnapshot(
            exitingAppPlaying = exitingPlaying,
            otherAppPlaying = otherPlaying,
            musicOutputActive = musicActive,
        )
    }

    private fun cancelPendingExit(clearSavedVolume: Boolean = false) {
        pendingExitCheckRunnable?.let { workerHandler?.removeCallbacks(it) }
        pendingExitCheckRunnable = null
        pendingExit = null
        if (clearSavedVolume) {
            savedSystemVolume = null
        }
    }

    private fun onManualMusicVolumeChangeDuringExit() {
        val pending = pendingExit ?: return
        // Ignore stray internal calls within the initial gesture grace window.
        if (SystemClock.elapsedRealtime() - pending.createdAtMs < MANUAL_OVERRIDE_GRACE_MS) return
        pendingExit = null
        savedSystemVolume = null
        workerHandler?.post {
            pendingExitCheckRunnable?.let { workerHandler?.removeCallbacks(it) }
            pendingExitCheckRunnable = null
        }
    }

    private fun schedulePendingExitCheck(delayMs: Long) {
        val handler = workerHandler ?: return
        pendingExitCheckRunnable?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { evaluatePendingExit() }
        pendingExitCheckRunnable = runnable
        handler.postDelayed(runnable, delayMs.coerceAtLeast(16L))
    }

    private fun evaluatePendingExit() {
        val pending = pendingExit ?: return
        if (activeManagedPkg != null) {
            cancelPendingExit(clearSavedVolume = false)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - pending.createdAtMs
        if (elapsed < GESTURE_GRACE_MS) {
            schedulePendingExitCheck(GESTURE_GRACE_MS - elapsed)
            return
        }

        val audio = systemAudioManager
            ?: (systemContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.also { systemAudioManager = it }
        if (audio == null) {
            cancelPendingExit(clearSavedVolume = true)
            return
        }

        val snapshot = inspectMediaPlayback(audio, pending.targetUid)
        if (snapshot.exitingAppPlaying) {
            pending.silenceDetectedAtMs = 0L
            pending.bufferDrainChecks = 0
            // AudioPlaybackCallback will wake us immediately when playback stops;
            // keep a light safety re-check during the first few seconds just in case.
            if (elapsed < PLAYBACK_FALLBACK_WINDOW_MS) {
                schedulePendingExitCheck(PLAYBACK_FALLBACK_POLL_MS)
            }
            return
        }

        if (!snapshot.otherAppPlaying && snapshot.musicOutputActive) {
            if (pending.bufferDrainChecks < MAX_BUFFER_DRAIN_CHECKS) {
                pending.bufferDrainChecks++
                pending.silenceDetectedAtMs = 0L
                schedulePendingExitCheck(BUFFER_DRAIN_POLL_MS)
                return
            }
        }

        if (pending.silenceDetectedAtMs == 0L) {
            pending.silenceDetectedAtMs = now
            schedulePendingExitCheck(SILENCE_SETTLE_MS)
            return
        }
        val silentFor = now - pending.silenceDetectedAtMs
        if (silentFor < SILENCE_SETTLE_MS) {
            schedulePendingExitCheck(SILENCE_SETTLE_MS - silentFor)
            return
        }

        if (pendingExit !== pending) return
        cancelPendingExit(clearSavedVolume = true)
        runCatching {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return
            val targetVol = if (globalLockActive && globalLockedMusicIndex >= 0) {
                globalLockedMusicIndex
            } else {
                pending.restoreVolume
            }
            val clamped = targetVol.coerceIn(0, max)
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (current != clamped) {
                setSystemMusicVolume(audio, clamped)
                log(
                    Log.INFO,
                    TAG,
                    "[sys] restored ${pending.appKey} after media stopped: $current -> $clamped",
                )
            }
        }.onFailure {
            log(Log.ERROR, TAG, "delayed restore failed for ${pending.appKey}", it)
        }
    }

    private fun captureSystemContext(atmsInstance: Any?) {
        if (atmsInstance == null) return
        if (systemContext == null) {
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
        val ctx = systemContext ?: return
        registerSubspaceReceiver(ctx)
        remotePrefs?.let { prefs ->
            if (!globalLockActive && prefs.getBoolean(PrefsKeys.GLOBAL_LOCK_ENABLED, false)) {
                refreshGlobalLockState(prefs, applyNow = true)
            }
        }
    }

    private fun extractActivityUserId(activityRecord: Any?): Int {
        if (activityRecord == null) return 0
        var field = activityRecordUserIdField
        if (field == null) {
            field = findField(activityRecord.javaClass, "mUserId")
            field?.isAccessible = true
            activityRecordUserIdField = field
        }
        val fromField = runCatching { field?.getInt(activityRecord) }.getOrNull()
        if (fromField != null) return fromField

        var infoField = activityRecordInfoField
        if (infoField == null) {
            infoField = findField(activityRecord.javaClass, "info")
            infoField?.isAccessible = true
            activityRecordInfoField = infoField
        }
        val activityInfo = runCatching { infoField?.get(activityRecord) }.getOrNull() as? ActivityInfo
        val appUid = activityInfo?.applicationInfo?.uid ?: return 0
        return appUid / 100000
    }

    private fun registerSubspaceReceiver(ctx: Context) {
        if (!subspaceReceiverRegistered.compareAndSet(false, true)) return
        runCatching {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action != PrefsKeys.ACTION_QUERY_SUBSPACE) return
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val sender = sentFromPackage
                        if (sender != MODULE_PACKAGE) return
                    } else if (intent.getStringExtra(PrefsKeys.EXTRA_CALLER) != MODULE_PACKAGE) {
                        return
                    }
                    val resultReceiver = intent.getParcelableExtra(
                        PrefsKeys.EXTRA_RECEIVER,
                        ResultReceiver::class.java,
                    ) ?: return
                    val queryType = intent.getStringExtra(PrefsKeys.EXTRA_QUERY_TYPE) ?: return
                    val userId = intent.getIntExtra(PrefsKeys.EXTRA_USER_ID, -1)
                    val packages = intent.getStringArrayListExtra(PrefsKeys.EXTRA_PACKAGES)

                    bridgeExecutor.execute {
                        when (queryType) {
                            PrefsKeys.QUERY_TYPE_LIST -> handleSubspaceListQuery(ctx, resultReceiver)
                            PrefsKeys.QUERY_TYPE_ICONS -> {
                                if (userId > 0 && !packages.isNullOrEmpty()) {
                                    handleSubspaceIconQuery(ctx, userId, packages, resultReceiver)
                                } else {
                                    resultReceiver.send(0, Bundle())
                                }
                            }
                        }
                    }
                }
            }
            ctx.registerReceiver(
                receiver,
                IntentFilter(PrefsKeys.ACTION_QUERY_SUBSPACE),
                null,
                ensureWorkerHandler(),
                Context.RECEIVER_EXPORTED,
            )
            subspaceReceiver = receiver
            log(Log.INFO, TAG, "subspace query receiver registered")
        }.onFailure {
            subspaceReceiverRegistered.set(false)
            log(Log.ERROR, TAG, "failed to register subspace receiver", it)
        }
    }

    private fun handleSubspaceListQuery(ctx: Context, receiver: ResultReceiver) {
        val result = Bundle()
        runCatching {
            val users = querySecondaryUsers(ctx)
            val userIds = IntArray(users.size)
            val userLabels = ArrayList<String>(users.size)
            val appUserIds = ArrayList<Int>()
            val appPackages = ArrayList<String>()
            val appLabels = ArrayList<String>()
            val appIsSystem = ArrayList<Boolean>()

            users.forEachIndexed { idx, user ->
                userIds[idx] = user.userId
                userLabels.add(user.label)
                val apps = queryAppsForUser(ctx, user.userId)
                for (app in apps) {
                    appUserIds.add(user.userId)
                    appPackages.add(app.packageName)
                    appLabels.add(app.label)
                    appIsSystem.add(app.isSystem)
                }
            }

            result.putIntArray("user_ids", userIds)
            result.putStringArrayList("user_labels", userLabels)
            result.putIntArray("app_user_ids", appUserIds.toIntArray())
            result.putStringArrayList("app_packages", appPackages)
            result.putStringArrayList("app_labels", appLabels)
            result.putBooleanArray("app_is_system", appIsSystem.toBooleanArray())
            log(Log.INFO, TAG, "subspace list query: users=${users.size}, apps=${appPackages.size}")
        }.onFailure {
            log(Log.ERROR, TAG, "subspace list query failed", it)
        }
        runCatching { receiver.send(0, result) }
    }

    private fun handleSubspaceIconQuery(
        ctx: Context,
        userId: Int,
        packages: List<String>,
        receiver: ResultReceiver,
    ) {
        val result = Bundle()
        runCatching {
            val userPm = createUserContext(ctx, userId)?.packageManager ?: ctx.packageManager
            val hostPm = ctx.packageManager
            for (pkg in packages.take(20)) {
                val bytes = runCatching {
                    val drawable = loadUnbadgedAppIcon(hostPm, userPm, pkg)
                    drawable?.let { encodeDrawableToWebp(it, 88) }
                }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    result.putByteArray(pkg, bytes)
                }
            }
        }.onFailure {
            log(Log.ERROR, TAG, "subspace icon query failed for user $userId", it)
        }
        runCatching { receiver.send(0, result) }
    }

    private fun loadUnbadgedAppIcon(
        hostPm: PackageManager,
        userPm: PackageManager,
        pkg: String,
    ): Drawable? {
        // Prefer user 0's raw icon when the package also exists in Owner (always unbadged).
        runCatching {
            val hostInfo = hostPm.getApplicationInfo(pkg, 0)
            return hostInfo.loadUnbadgedIcon(hostPm)
        }
        // Otherwise load the unbadged icon directly from the target user's PackageManager.
        runCatching {
            val userInfo = userPm.getApplicationInfo(
                pkg,
                PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
            )
            return userInfo.loadUnbadgedIcon(userPm)
        }
        return runCatching { userPm.getApplicationIcon(pkg) }.getOrNull()
    }

    private data class QueriedUser(
        val userId: Int,
        val label: String,
    )

    private data class QueriedUserApp(
        val packageName: String,
        val label: String,
        val isSystem: Boolean,
    )

    private fun querySecondaryUsers(ctx: Context): List<QueriedUser> {
        val um = ctx.getSystemService(Context.USER_SERVICE) as? UserManager ?: return emptyList()
        val rawUsers: List<*> = runCatching {
            val m = um.javaClass.getMethod("getUsers", Boolean::class.javaPrimitiveType)
            m.invoke(um, true) as? List<*>
        }.getOrNull() ?: runCatching {
            val m = um.javaClass.getMethod("getUsers")
            m.invoke(um) as? List<*>
        }.getOrNull() ?: runCatching {
            val m = um.javaClass.getMethod("getAliveUsers")
            m.invoke(um) as? List<*>
        }.getOrNull() ?: return emptyList()

        val found = ArrayList<QueriedUser>()
        for (item in rawUsers) {
            if (item == null) continue
            val id = runCatching {
                findField(item.javaClass, "id")?.apply { isAccessible = true }?.getInt(item)
            }.getOrNull() ?: continue
            if (id <= 0) continue

            val rawName = runCatching {
                findField(item.javaClass, "name")?.apply { isAccessible = true }?.get(item) as? String
            }.getOrNull()?.trim()
            val display = when {
                !rawName.isNullOrEmpty() -> rawName
                id == 999 -> "XSpace"
                else -> "用户 $id"
            }
            found.add(QueriedUser(id, display))
        }

        return found.sortedBy { it.userId }
    }

    private fun createUserContext(ctx: Context, userId: Int): Context? {
        val userHandle = runCatching {
            UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType)
                .invoke(null, userId) as? UserHandle
        }.getOrNull() ?: return null
        return runCatching {
            ctx.javaClass.getMethod("createContextAsUser", UserHandle::class.java, Int::class.javaPrimitiveType)
                .invoke(ctx, userHandle, 0) as? Context
        }.getOrNull()
    }

    private fun queryAppsForUser(ctx: Context, userId: Int): List<QueriedUserApp> {
        val userCtx = createUserContext(ctx, userId)
        val userPm = userCtx?.packageManager
        val matchFlags = PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE

        val appInfos: List<ApplicationInfo> = if (userPm != null) {
            val launcherInfos = runCatching {
                userPm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                    matchFlags,
                ).mapNotNull { it.activityInfo?.applicationInfo }
            }.getOrDefault(emptyList())
            val mainInfos = runCatching {
                userPm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN),
                    matchFlags,
                ).mapNotNull { it.activityInfo?.applicationInfo }
            }.getOrDefault(emptyList())
            val combined = (launcherInfos + mainInfos).distinctBy { it.packageName }
            if (combined.isNotEmpty()) {
                combined
            } else {
                runCatching { userPm.getInstalledApplications(matchFlags) }.getOrDefault(emptyList())
            }
        } else {
            runCatching {
                val m = ctx.packageManager.javaClass.getMethod(
                    "getInstalledApplicationsAsUser",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
                @Suppress("UNCHECKED_CAST")
                (m.invoke(ctx.packageManager, matchFlags, userId) as? List<ApplicationInfo>).orEmpty()
            }.getOrDefault(emptyList())
        }

        val labelPm = userPm ?: ctx.packageManager
        return appInfos
            .asSequence()
            .filter { it.packageName != MODULE_PACKAGE && it.packageName != "android" }
            .distinctBy { it.packageName }
            .map { info ->
                val label = runCatching {
                    labelPm.getApplicationLabel(info).toString()
                }.getOrDefault(info.packageName)
                val isSystem = (info.flags and (
                    ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                    )) != 0
                QueriedUserApp(info.packageName, label, isSystem)
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    private fun encodeDrawableToWebp(drawable: Drawable, sizePx: Int): ByteArray? {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        val out = ByteArrayOutputStream()
        val ok = bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, out)
        bitmap.recycle()
        return if (ok) out.toByteArray() else null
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
                    key.startsWith("global_lock_") -> {
                        refreshGlobalLockState(prefs, applyNow = true)
                        refreshActiveLockState(prefs)
                    }

                    key == PrefsKeys.MANAGED_APPS -> {
                        syncManagedApps(prefs)
                        refreshActiveLockState(prefs)
                    }

                    key.startsWith("volume_") -> {
                        val pkg = key.removePrefix("volume_")
                        rememberedVolumes.remove(pkg)
                        lastProcessTokens.remove(pkg)
                        if (pkg == activeManagedPkg) {
                            refreshActiveLockState(prefs)
                        }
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

                    key.startsWith("lock_") -> {
                        val pkg = key.removePrefix("lock_")
                        lastProcessTokens.remove(pkg)
                        if (pkg == activeManagedPkg) {
                            refreshActiveLockState(prefs)
                        }
                    }

                    key.startsWith("app_enabled_") -> {
                        val pkg = key.removePrefix("app_enabled_")
                        lastProcessTokens.remove(pkg)
                        if (pkg == activeManagedPkg) {
                            refreshActiveLockState(prefs)
                        }
                    }
                }
            }
            prefsListener = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)
            refreshGlobalLockState(prefs, applyNow = true)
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

    private fun handleForegroundChanged(newPkg: String, processToken: Int, appUid: Int) {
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

            val prevActive = activeManagedPkg
            val prevUid = activeManagedUid
            val globalOverridesMusic = globalLockActive &&
                !globalPerAppPriority &&
                globalLockedMusicIndex >= 0

            if (prevActive != null && prevActive != newPkg && !globalOverridesMusic) {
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
                    prefs.contains(PrefsKeys.lockKey(newPkg)) ||
                    prefs.contains(PrefsKeys.appEnabledKey(newPkg))
            }
            val appEnabled = isManaged &&
                prefs.getBoolean(PrefsKeys.appEnabledKey(newPkg), true)

            if (appEnabled) {
                val returningFromPending = pendingExit?.appKey == newPkg
                cancelPendingExit(clearSavedVolume = false)

                val lockEnabled = prefs.getBoolean(PrefsKeys.lockKey(newPkg), false)
                val remember = !lockEnabled && prefs.getBoolean(PrefsKeys.rememberKey(newPkg), false)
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
                activeManagedUid = if (appUid > 0) appUid else resolveAppUid(ctx, newPkg)

                if (globalOverridesMusic) {
                    appLockedMusicIndex = -1
                    if (current != globalLockedMusicIndex) {
                        setSystemMusicVolume(audio, globalLockedMusicIndex)
                    }
                    return
                }

                val shouldApply = isColdStart || readOnBackground || remember || restoreOnExit || lockEnabled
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
                    appLockedMusicIndex = if (lockEnabled) target else -1
                    if (!returningFromPending && current != target) {
                        setSystemMusicVolume(audio, target)
                        val after = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        log(
                            Log.INFO,
                            TAG,
                            "[sys] $newPkg: $current -> $target (after=$after, $effectivePercent%, cold=$isColdStart, lock=$lockEnabled)",
                        )
                    } else if (returningFromPending && lockEnabled && current != target) {
                        setSystemMusicVolume(audio, target)
                    }
                } else {
                    appLockedMusicIndex = -1
                }
            } else {
                appLockedMusicIndex = -1
                if (prevActive != null) {
                    activeManagedPkg = null
                    activeManagedUid = -1
                    val shouldRestore = prefs.getBoolean(PrefsKeys.restoreKey(prevActive), false)
                    val globalMediaRestore = if (globalLockActive && globalLockedMusicIndex >= 0) {
                        globalLockedMusicIndex
                    } else {
                        null
                    }
                    val restoreTarget = globalMediaRestore ?: if (shouldRestore) savedSystemVolume else null
                    if (restoreTarget != null) {
                        ensureAudioPlaybackCallback(audio)
                        val targetUid = if (prevUid > 0) prevUid else resolveAppUid(ctx, prevActive)
                        pendingExit = PendingExit(
                            appKey = prevActive,
                            targetUid = targetUid,
                            restoreVolume = restoreTarget.coerceIn(0, max),
                            createdAtMs = SystemClock.elapsedRealtime(),
                        )
                        schedulePendingExitCheck(GESTURE_GRACE_MS)
                    } else {
                        cancelPendingExit(clearSavedVolume = true)
                    }
                }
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
            enabled = prefs.getBoolean(appEnabledKey, true)
            restoreOnExit = prefs.getBoolean(restoreKey, false)
            targetPercent = prefs.getInt(percentKey, PrefsKeys.DEFAULT_PERCENT).coerceIn(0, 100)

            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                when (key) {
                    appEnabledKey -> {
                        enabled = prefs.getBoolean(appEnabledKey, true)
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
            enabled = prefs.getBoolean(PrefsKeys.appEnabledKey(activity.packageName), true)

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
            if (systemServerMode) {
                val userZero = runCatching {
                    UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType)
                        .invoke(null, 0) as? UserHandle
                }.getOrNull()
                if (userZero != null) {
                    val sentAsUser = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            val options = BroadcastOptions.makeBasic()
                                .setShareIdentityEnabled(true)
                                .toBundle()
                            context.javaClass.getMethod(
                                "sendBroadcastAsUser",
                                Intent::class.java,
                                UserHandle::class.java,
                                String::class.java,
                                Bundle::class.java,
                            ).invoke(context, broadcast, userZero, null, options)
                        } else {
                            context.javaClass.getMethod(
                                "sendBroadcastAsUser",
                                Intent::class.java,
                                UserHandle::class.java,
                            ).invoke(context, broadcast, userZero)
                        }
                        true
                    }.getOrDefault(false)
                    if (sentAsUser) return
                }
            }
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
        private const val GESTURE_GRACE_MS = 300L
        private const val MANUAL_OVERRIDE_GRACE_MS = 250L
        private const val SILENCE_SETTLE_MS = 180L
        private const val BUFFER_DRAIN_POLL_MS = 120L
        private const val MAX_BUFFER_DRAIN_CHECKS = 15
        private const val PLAYBACK_FALLBACK_WINDOW_MS = 5000L
        private const val PLAYBACK_FALLBACK_POLL_MS = 500L
        private const val PLAYER_STATE_STARTED = 2
        private val IGNORED_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )
    }
}

package com.thurscvc.perappvolume

import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

internal data class SubspaceUser(
    val userId: Int,
    val label: String,
)

internal data class SubspaceAppInfo(
    val userId: Int,
    val userLabel: String,
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

internal data class SubspaceSnapshot(
    val users: List<SubspaceUser>,
    val apps: List<SubspaceAppInfo>,
)

internal object SubspaceBridge {

    private const val QUERY_TIMEOUT_MS = 2500L
    private const val ICON_BATCH_SIZE = 12
    private const val ICON_CACHE_DIR = "subspace_icons_v2"

    suspend fun querySubspaces(context: Context): SubspaceSnapshot? = withContext(Dispatchers.IO) {
        val bundle = sendBridgeQuery(
            context = context,
            type = PrefsKeys.QUERY_TYPE_LIST,
        ) ?: return@withContext null

        val userIds = bundle.getIntArray("user_ids") ?: return@withContext null
        val userLabels = bundle.getStringArrayList("user_labels") ?: return@withContext null
        if (userIds.isEmpty() || userIds.size != userLabels.size) {
            return@withContext SubspaceSnapshot(emptyList(), emptyList())
        }

        val users = userIds.indices.map { i ->
            SubspaceUser(userIds[i], userLabels[i])
        }
        val userLabelMap = users.associate { it.userId to it.label }

        val appUserIds = bundle.getIntArray("app_user_ids") ?: IntArray(0)
        val appPackages = bundle.getStringArrayList("app_packages") ?: arrayListOf()
        val appLabels = bundle.getStringArrayList("app_labels") ?: arrayListOf()
        val appIsSystem = bundle.getBooleanArray("app_is_system") ?: BooleanArray(0)
        val count = minOf(appUserIds.size, appPackages.size, appLabels.size, appIsSystem.size)

        val apps = ArrayList<SubspaceAppInfo>(count)
        val uiEditor = UiPrefs.get(context).edit()
        users.forEach { user ->
            uiEditor.putString(UiPrefs.subspaceUserLabelKey(user.userId), user.label)
        }
        for (i in 0 until count) {
            val uid = appUserIds[i]
            val pkg = appPackages[i]
            val label = appLabels[i]
            val key = PrefsKeys.appKey(pkg, uid)
            uiEditor.putString(UiPrefs.subspaceAppLabelKey(key), label)
            apps.add(
                SubspaceAppInfo(
                    userId = uid,
                    userLabel = userLabelMap[uid] ?: defaultUserLabel(uid),
                    packageName = pkg,
                    label = label,
                    isSystem = appIsSystem[i],
                ),
            )
        }
        uiEditor.apply()

        SubspaceSnapshot(users, apps)
    }

    fun loadCachedIcon(context: Context, userId: Int, packageName: String): ImageBitmap? {
        if (userId <= 0) return null
        val file = iconFile(context, userId, packageName)
        if (!file.exists()) return null
        return runCatching {
            val bytes = file.readBytes()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    suspend fun fetchIcons(
        context: Context,
        userId: Int,
        packages: List<String>,
        onBatchLoaded: (Map<String, ImageBitmap>) -> Unit = {},
    ): Map<String, ImageBitmap> = withContext(Dispatchers.IO) {
        if (userId <= 0 || packages.isEmpty()) return@withContext emptyMap()

        val result = HashMap<String, ImageBitmap>(packages.size)
        val missing = ArrayList<String>()

        for (pkg in packages.distinct()) {
            val cached = loadCachedIcon(context, userId, pkg)
            if (cached != null) {
                result[pkg] = cached
            } else {
                missing.add(pkg)
            }
        }
        if (result.isNotEmpty()) {
            onBatchLoaded(HashMap(result))
        }

        if (missing.isEmpty()) return@withContext result

        val dir = File(context.cacheDir, ICON_CACHE_DIR).apply { mkdirs() }
        for (chunk in missing.chunked(ICON_BATCH_SIZE)) {
            val bundle = sendBridgeQuery(
                context = context,
                type = PrefsKeys.QUERY_TYPE_ICONS,
                userId = userId,
                packages = ArrayList(chunk),
            ) ?: continue

            val batch = HashMap<String, ImageBitmap>(chunk.size)
            for (pkg in chunk) {
                val bytes = bundle.getByteArray(pkg) ?: continue
                if (bytes.isEmpty()) continue
                val bmp = runCatching {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull() ?: continue
                runCatching {
                    File(dir, iconFileName(userId, pkg)).writeBytes(bytes)
                }
                result[pkg] = bmp
                batch[pkg] = bmp
            }
            if (batch.isNotEmpty()) {
                onBatchLoaded(batch)
            }
        }

        result
    }

    fun defaultUserLabel(userId: Int): String = when (userId) {
        0 -> "机主"
        999 -> "XSpace"
        else -> "用户 $userId"
    }

    private fun iconFile(context: Context, userId: Int, packageName: String): File =
        File(File(context.cacheDir, ICON_CACHE_DIR), iconFileName(userId, packageName))

    private fun iconFileName(userId: Int, packageName: String): String {
        val safePkg = packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return "u${userId}_${safePkg}.webp"
    }

    private suspend fun sendBridgeQuery(
        context: Context,
        type: String,
        userId: Int = -1,
        packages: ArrayList<String>? = null,
    ): Bundle? = withTimeoutOrNull(QUERY_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    if (cont.isActive) {
                        cont.resume(resultData)
                    }
                }
            }
            val intent = Intent(PrefsKeys.ACTION_QUERY_SUBSPACE)
                .setPackage("android")
                .putExtra(PrefsKeys.EXTRA_CALLER, context.packageName)
                .putExtra(PrefsKeys.EXTRA_RECEIVER, receiver)
                .putExtra(PrefsKeys.EXTRA_QUERY_TYPE, type)
            if (userId > 0) {
                intent.putExtra(PrefsKeys.EXTRA_USER_ID, userId)
            }
            if (packages != null) {
                intent.putStringArrayListExtra(PrefsKeys.EXTRA_PACKAGES, packages)
            }

            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val options = BroadcastOptions.makeBasic()
                        .setShareIdentityEnabled(true)
                        .toBundle()
                    context.sendBroadcast(intent, null, options)
                } else {
                    context.sendBroadcast(intent)
                }
            }.onFailure {
                if (cont.isActive) {
                    cont.resume(null)
                }
            }
        }
    }
}

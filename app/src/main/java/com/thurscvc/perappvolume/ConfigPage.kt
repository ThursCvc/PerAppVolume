package com.thurscvc.perappvolume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRowDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.AddCircle
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.abs
import kotlin.math.roundToInt

private data class ScopedApp(
    val appKey: String,
    val userId: Int,
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
)

private const val MODE_COLD_START = 0
private const val MODE_EVERY_RESUME = 1
private const val MODE_REMEMBER = 2
private const val MODE_LOCK = 3

@Composable
internal fun ConfigPage(
    bottomSpace: Dp,
    refreshKey: Int,
    scrollToTopKey: Int = 0,
    onAddApp: () -> Unit,
) {
    val context = LocalContext.current
    val background = MiuixTheme.colorScheme.surface
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
    val backdrop = rememberLayerBackdrop(backgroundColor = background)
    val isListAtTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
    }
    LaunchedEffect(isListAtTop) {
        if (isListAtTop) {
            scrollBehavior.state.contentOffset = 0f
        }
    }
    LaunchedEffect(scrollToTopKey) {
        if (scrollToTopKey > 0) {
            listState.scrollToItem(0, 0)
            scrollBehavior.state.heightOffset = 0f
            scrollBehavior.state.contentOffset = 0f
        }
    }
    val isContentScrolled by remember {
        derivedStateOf {
            scrollBehavior.state.collapsedFraction > 0.05f ||
                listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 4
        }
    }
    var pullDownOffsetPx by remember { mutableFloatStateOf(0f) }
    val activeApps = App.activeApps
    val density = LocalDensity.current
    val iconSizePx = with(density) { 44.dp.roundToPx() }
    val rememberedUpdates = remember { mutableStateMapOf<String, Int>() }
    val subspaceIcons = remember { mutableStateMapOf<String, ImageBitmap>() }
    val removingApps = remember { mutableStateMapOf<String, Boolean>() }
    val coroutineScope = rememberCoroutineScope()
    val removeCurve = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
    val uiPrefs = remember { UiPrefs.get(context) }

    DisposableEffect(context, activeApps) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action != RememberStore.ACTION) return
                val packageName = intent.getStringExtra("package") ?: return
                if (packageName !in activeApps) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val sender = sentFromPackage
                    if (sender != null && sender != "android" && sender != packageName) return
                }
                val remembered = intent.getIntExtra("percent", -1)
                if (remembered in 0..100) {
                    rememberedUpdates[packageName] = remembered
                }
            }
        }

        context.registerReceiver(
            receiver,
            IntentFilter(RememberStore.ACTION),
            Context.RECEIVER_EXPORTED,
        )

        onDispose {
            runCatching {
                context.unregisterReceiver(receiver)
            }
        }
    }

    val apps = remember(activeApps, iconSizePx, subspaceIcons.size) {
        val packageManager = context.packageManager
        activeApps.map { appKey ->
            val userId = PrefsKeys.parseUserId(appKey)
            val packageName = PrefsKeys.parsePackageName(appKey)
            val applicationInfo = runCatching {
                packageManager.getApplicationInfo(packageName, 0)
            }.getOrNull()

            val localLabel = applicationInfo?.let {
                runCatching {
                    packageManager.getApplicationLabel(it).toString()
                }.getOrNull()
            }
            val label = if (userId == 0) {
                localLabel ?: packageName
            } else {
                uiPrefs.getString(UiPrefs.subspaceAppLabelKey(appKey), null)
                    ?: localLabel
                    ?: packageName
            }

            val icon = if (userId == 0) {
                runCatching {
                    packageManager.getApplicationIcon(packageName).toImageBitmap(iconSizePx)
                }.getOrNull()
            } else {
                // Prefer User 0's unbadged icon when also installed in Owner, then unbadged cache.
                runCatching {
                    packageManager.getApplicationInfo(packageName, 0)
                        .loadUnbadgedIcon(packageManager)
                        .toImageBitmap(iconSizePx)
                }.getOrNull()
                    ?: subspaceIcons[appKey]
                    ?: SubspaceBridge.loadCachedIcon(context, userId, packageName)
            }

            ScopedApp(appKey, userId, packageName, label, icon)
        }.sortedWith(compareBy<ScopedApp> { it.userId }.thenBy { it.label })
    }

    LaunchedEffect(activeApps, App.hasSystemScope) {
        if (!App.hasSystemScope) return@LaunchedEffect
        val secondaryByUser = activeApps
            .map { it to PrefsKeys.parseUserId(it) }
            .filter { it.second > 0 }
            .groupBy({ it.second }, { PrefsKeys.parsePackageName(it.first) })
        if (secondaryByUser.isEmpty()) return@LaunchedEffect

        val mainHandler = Handler(Looper.getMainLooper())
        secondaryByUser.forEach { (uid, pkgs) ->
            val missing = pkgs.filter { pkg ->
                subspaceIcons[PrefsKeys.appKey(pkg, uid)] == null &&
                    SubspaceBridge.loadCachedIcon(context, uid, pkg) == null
            }
            if (missing.isNotEmpty()) {
                SubspaceBridge.fetchIcons(context, uid, missing) { batch ->
                    mainHandler.post {
                        batch.forEach { (pkg, bmp) ->
                            subspaceIcons[PrefsKeys.appKey(pkg, uid)] = bmp
                        }
                    }
                }
            }
        }
    }

    val isLargeScreen = LocalIsLargeScreen.current
    val railStartInset = LocalRailStartInset.current()

    Scaffold(
        topBar = {
            AppTopBar(
                title = "音量配置",
                scrollBehavior = scrollBehavior,
                background = background,
                backdrop = backdrop,
                isContentScrolled = isContentScrolled,
                bottomContent = {
                    CenteredMaxWidth(
                        maxWidth = if (isLargeScreen) 960.dp else Dp.Unspecified,
                    ) {
                        TopBarPinnedSurface(
                            scrollBehavior = scrollBehavior,
                            listState = listState,
                            backdrop = backdrop,
                            cornerRadius = 16.dp,
                            pullDownOffsetPx = { pullDownOffsetPx },
                            insideMargin = PaddingValues(16.dp),
                            pressFeedbackType = PressFeedbackType.Sink,
                            showIndication = true,
                            onClick = onAddApp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(top = 12.dp, bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.AddCircle,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "添加应用",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "从已安装应用中选择",
                                        fontSize = 14.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                Icon(
                                    imageVector = MiuixIcons.ChevronForward,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                },
            )
        },
        popupHost = {},
        containerColor = Color.Transparent,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(background),
        ) {
            val contentWidth = (maxWidth - railStartInset - 24.dp).coerceAtLeast(0.dp)
            val useTwoColumns = contentWidth >= TWO_COLUMN_WIDTH_DP.dp
            val onRemoveApp: (ScopedApp) -> Unit = { target ->
                if (removingApps[target.appKey] != true) {
                    removingApps[target.appKey] = true
                    coroutineScope.launch {
                        delay(310L)
                        rememberedUpdates.remove(target.appKey)
                        App.clearAppConfig(context, target.appKey)
                        if (App.hasSystemScope) {
                            App.removeManagedApp(target.appKey)
                        } else {
                            App.removeScope(target.packageName)
                        }
                        removingApps.remove(target.appKey)
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical(
                        onOffsetChanged = { offset ->
                            pullDownOffsetPx = offset.coerceAtLeast(0f)
                        },
                    )
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = railStartInset + 12.dp,
                    top = innerPadding.calculateTopPadding() + 4.dp,
                    end = 12.dp,
                    bottom = bottomSpace,
                ),
            ) {
                if (apps.isEmpty()) {
                    item {
                        Text(
                            text = "还没有添加应用\n点击上方“添加应用”开始",
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (useTwoColumns) {
                    val rows = apps.chunked(2)
                    items(rows, key = { row -> row.joinToString("|") { it.appKey } }) { rowApps ->
                        CenteredMaxWidth(maxWidth = 960.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                rowApps.forEach { app ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        val isRemoving = removingApps[app.appKey] == true
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = !isRemoving,
                                            exit = fadeOut(tween(220, easing = removeCurve)) + shrinkVertically(
                                                animationSpec = tween(280, easing = removeCurve),
                                                shrinkTowards = Alignment.Top,
                                            ),
                                        ) {
                                            Box(modifier = Modifier.padding(bottom = 12.dp)) {
                                                AppVolumeCard(
                                                    app = app,
                                                    refreshKey = refreshKey,
                                                    rememberedUpdate = rememberedUpdates[app.appKey],
                                                    onRememberedCleared = { rememberedUpdates.remove(app.appKey) },
                                                    onRemove = { onRemoveApp(app) },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (rowApps.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    items(apps, key = { it.appKey }) { app ->
                        CenteredMaxWidth(
                            maxWidth = if (isLargeScreen) 640.dp else Dp.Unspecified,
                        ) {
                            val isRemoving = removingApps[app.appKey] == true
                            AnimatedVisibility(
                                visible = !isRemoving,
                                exit = fadeOut(tween(220, easing = removeCurve)) + shrinkVertically(
                                    animationSpec = tween(280, easing = removeCurve),
                                    shrinkTowards = Alignment.Top,
                                ),
                            ) {
                                Box(modifier = Modifier.padding(bottom = 12.dp)) {
                                    AppVolumeCard(
                                        app = app,
                                        refreshKey = refreshKey,
                                        rememberedUpdate = rememberedUpdates[app.appKey],
                                        onRememberedCleared = { rememberedUpdates.remove(app.appKey) },
                                        onRemove = { onRemoveApp(app) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppVolumeCard(
    app: ScopedApp,
    refreshKey: Int,
    rememberedUpdate: Int?,
    onRememberedCleared: () -> Unit,
    onRemove: () -> Unit,
) {
    val prefs = App.prefs
    val appKey = app.appKey
    val key = PrefsKeys.volumeKey(appKey)
    val enabledKey = PrefsKeys.appEnabledKey(appKey)
    val context = LocalContext.current
    val uiPrefs = remember { UiPrefs.get(context) }
    val expandedKey = remember(appKey) { UiPrefs.cardExpandedKey(appKey) }

    var expanded by remember(appKey) {
        mutableStateOf(uiPrefs.getBoolean(expandedKey, false))
    }

    var percent by remember(appKey, prefs, refreshKey) {
        val remembered = if (prefs?.getBoolean(PrefsKeys.rememberKey(appKey), false) == true) {
            RememberStore.get(context, appKey)
        } else {
            -1
        }
        mutableIntStateOf(
            if (remembered in 0..100) {
                remembered
            } else {
                prefs?.getInt(key, PrefsKeys.DEFAULT_PERCENT)
                    ?.coerceIn(0, 100)
                    ?: PrefsKeys.DEFAULT_PERCENT
            },
        )
    }
    var appEnabled by remember(appKey, prefs, refreshKey) {
        mutableStateOf(prefs?.getBoolean(enabledKey, true) ?: true)
    }
    var rememberEnabled by remember(appKey, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.rememberKey(appKey), false) ?: false,
        )
    }
    var readOnBackground by remember(appKey, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.backgroundReadKey(appKey), false) ?: false,
        )
    }
    var lockVolume by remember(appKey, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.lockKey(appKey), false) ?: false,
        )
    }
    var restoreOnExit by remember(appKey, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.restoreKey(appKey), false) ?: false,
        )
    }

    val hasSystemScope = App.hasSystemScope
    val controlMode = when {
        hasSystemScope && lockVolume -> MODE_LOCK
        rememberEnabled -> MODE_REMEMBER
        readOnBackground -> MODE_EVERY_RESUME
        else -> MODE_COLD_START
    }
    val displayPercent = if (rememberEnabled && rememberedUpdate in 0..100) {
        rememberedUpdate ?: percent
    } else {
        percent
    }

    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "card_arrow_rotation",
    )
    val cardBottomPadding by animateDpAsState(
        targetValue = if (expanded) 16.dp else 20.dp,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "card_bottom_padding",
    )

    // Use Miuix's native instant disabled colors across every element so
    // Slider, Checkbox, Icon, and Text dim on the exact same frame with zero flicker.
    val titleColor = if (appEnabled) scheme.onSurface else scheme.disabledOnSurface
    val secondaryColor = if (appEnabled) scheme.onSurfaceVariantSummary else scheme.disabledOnSurface
    val iconAlpha = if (appEnabled) 1f else 0.38f

    val modeLabels = remember(hasSystemScope) {
        if (hasSystemScope) {
            listOf("首次", "每次", "记忆", "锁死")
        } else {
            listOf("首次打开", "每次切入", "记忆音量")
        }
    }
    val statusSummary = remember(appEnabled, controlMode, restoreOnExit) {
        if (!appEnabled) {
            "已停用"
        } else {
            val modeText = when (controlMode) {
                MODE_LOCK -> "音量锁死"
                MODE_REMEMBER -> "记忆上次音量"
                MODE_EVERY_RESUME -> "每次切入重置"
                else -> "仅首次打开"
            }
            if (restoreOnExit) "$modeText 退出恢复" else modeText
        }
    }
    val modeDescription = when (controlMode) {
        MODE_LOCK -> "应用前台期间锁死媒体音量，任何方式都无法更改"
        MODE_REMEMBER -> "自动记忆应用内调整的音量，再次进入时恢复"
        MODE_EVERY_RESUME -> "每次从后台切回应用时都重新应用设定音量"
        else -> "仅首次打开应用时应用设定音量，切回不干涉"
    }

    fun applyControlMode(mode: Int) {
        val liveMode = when {
            hasSystemScope && lockVolume -> MODE_LOCK
            rememberEnabled -> MODE_REMEMBER
            readOnBackground -> MODE_EVERY_RESUME
            else -> MODE_COLD_START
        }
        if (!appEnabled || mode == liveMode) return
        if (!hasSystemScope && mode == MODE_LOCK) return
        val editor = prefs?.edit()
        when (mode) {
            MODE_COLD_START -> {
                if (rememberEnabled) {
                    val current = if (rememberedUpdate in 0..100) rememberedUpdate ?: percent else percent
                    percent = current
                    editor?.putInt(key, current)
                    editor?.remove(PrefsKeys.rememberedValueKey(appKey))
                    onRememberedCleared()
                    RememberStore.remove(context, appKey)
                }
                lockVolume = false
                rememberEnabled = false
                readOnBackground = false
                editor?.putBoolean(PrefsKeys.lockKey(appKey), false)
                editor?.putBoolean(PrefsKeys.rememberKey(appKey), false)
                editor?.putBoolean(PrefsKeys.backgroundReadKey(appKey), false)
            }

            MODE_EVERY_RESUME -> {
                if (rememberEnabled) {
                    val current = if (rememberedUpdate in 0..100) rememberedUpdate ?: percent else percent
                    percent = current
                    editor?.putInt(key, current)
                    editor?.remove(PrefsKeys.rememberedValueKey(appKey))
                    onRememberedCleared()
                    RememberStore.remove(context, appKey)
                }
                lockVolume = false
                rememberEnabled = false
                readOnBackground = true
                editor?.putBoolean(PrefsKeys.lockKey(appKey), false)
                editor?.putBoolean(PrefsKeys.rememberKey(appKey), false)
                editor?.putBoolean(PrefsKeys.backgroundReadKey(appKey), true)
            }

            MODE_REMEMBER -> {
                lockVolume = false
                rememberEnabled = true
                readOnBackground = true
                editor?.putBoolean(PrefsKeys.lockKey(appKey), false)
                editor?.putBoolean(PrefsKeys.rememberKey(appKey), true)
                editor?.putBoolean(PrefsKeys.backgroundReadKey(appKey), true)
                val remembered = rememberedUpdate
                    ?.takeIf { it in 0..100 }
                    ?: RememberStore.get(context, appKey)
                if (remembered in 0..100) {
                    percent = remembered
                    editor?.putInt(key, remembered)
                }
            }

            MODE_LOCK -> {
                if (rememberEnabled) {
                    val current = if (rememberedUpdate in 0..100) rememberedUpdate ?: percent else percent
                    percent = current
                    editor?.putInt(key, current)
                    editor?.remove(PrefsKeys.rememberedValueKey(appKey))
                    onRememberedCleared()
                    RememberStore.remove(context, appKey)
                }
                lockVolume = true
                rememberEnabled = false
                readOnBackground = true
                editor?.putBoolean(PrefsKeys.lockKey(appKey), true)
                editor?.putBoolean(PrefsKeys.rememberKey(appKey), false)
                editor?.putBoolean(PrefsKeys.backgroundReadKey(appKey), true)
            }
        }
        editor?.apply()
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(
            start = 16.dp,
            top = 16.dp,
            end = 16.dp,
            bottom = cardBottomPadding,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            val next = !expanded
                            expanded = next
                            uiPrefs.edit().putBoolean(expandedKey, next).apply()
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (app.icon != null) {
                    Image(
                        bitmap = app.icon,
                        contentDescription = null,
                        modifier = Modifier
                            .size(44.dp)
                            .alpha(iconAlpha)
                            .clip(RoundedCornerShape(11.dp)),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .alpha(iconAlpha)
                            .clip(RoundedCornerShape(11.dp))
                            .background(scheme.surfaceContainerHigh),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = app.label,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (app.userId != 0) {
                            SpaceBadge(
                                userId = app.userId,
                                enabled = appEnabled,
                            )
                        }
                    }
                    Text(
                        text = statusSummary,
                        fontSize = 14.sp,
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = "$displayPercent%",
                    fontSize = 14.sp,
                    color = secondaryColor,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = appEnabled,
                    onCheckedChange = { value ->
                        appEnabled = value
                        prefs?.edit()
                            ?.putBoolean(enabledKey, value)
                            ?.apply()
                    },
                )
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = MiuixIcons.ChevronForward,
                    contentDescription = if (expanded) "收起选项" else "展开选项",
                    tint = secondaryColor,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = arrowRotation },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Slider(
                value = displayPercent.toFloat(),
                onValueChange = {
                    val value = it.roundToInt().coerceIn(0, 100)
                    if (value == displayPercent) return@Slider
                    percent = value
                    onRememberedCleared()

                    val editor = prefs?.edit()
                    if (editor != null) {
                        editor.putInt(key, value)
                        if (rememberEnabled) {
                            editor.putInt(PrefsKeys.rememberedValueKey(appKey), value)
                            RememberStore.put(context, appKey, value)
                        } else {
                            editor.remove(PrefsKeys.rememberedValueKey(appKey))
                            RememberStore.remove(context, appKey)
                        }
                        editor.apply()
                    }
                },
                onValueChangeFinished = {
                    val editor = prefs?.edit()
                    if (editor != null) {
                        editor.putInt(key, percent)
                        if (rememberEnabled) {
                            editor.putInt(PrefsKeys.rememberedValueKey(appKey), percent)
                            RememberStore.put(context, appKey, percent)
                        }
                        editor.apply()
                    }
                },
                valueRange = 0f..100f,
                enabled = appEnabled,
                colors = SliderDefaults.sliderColors(
                    foregroundColor = rememberVolumeSliderColor(
                        percent = displayPercent,
                        baseBlue = scheme.primary,
                        isDark = isDark,
                    ),
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180, easing = FastOutSlowInEasing)) + expandVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top,
                ),
                exit = fadeOut(tween(140, easing = FastOutSlowInEasing)) + shrinkVertically(
                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top,
                ),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "控制模式",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = titleColor,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    val candidateTextColor = if (appEnabled) {
                        scheme.onSurface.copy(alpha = 0.72f)
                    } else {
                        scheme.disabledOnSurface
                    }
                    ControlModeSegmentedSlider(
                        tabs = modeLabels,
                        selectedIndex = controlMode,
                        enabled = appEnabled,
                        onSelect = { mode -> applyControlMode(mode) },
                        trackColor = scheme.surface,
                        indicatorColor = if (appEnabled) scheme.primary else scheme.disabledSecondary,
                        selectedContentColor = if (appEnabled) scheme.onPrimary else scheme.disabledOnSurface,
                        contentColor = candidateTextColor,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = modeDescription,
                        fontSize = 14.sp,
                        color = secondaryColor,
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = appEnabled,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    val value = !restoreOnExit
                                    restoreOnExit = value
                                    prefs?.edit()
                                        ?.putBoolean(PrefsKeys.restoreKey(appKey), value)
                                        ?.apply()
                                },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "退出后恢复原音量",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = titleColor,
                            )
                            Text(
                                text = "离开应用后还原进入前的系统音量",
                                fontSize = 14.sp,
                                color = secondaryColor,
                            )
                        }
                        Checkbox(
                            state = if (restoreOnExit) ToggleableState.On else ToggleableState.Off,
                            enabled = appEnabled,
                            onClick = {
                                if (appEnabled) {
                                    val value = !restoreOnExit
                                    restoreOnExit = value
                                    prefs?.edit()
                                        ?.putBoolean(PrefsKeys.restoreKey(appKey), value)
                                        ?.apply()
                                }
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = app.packageName,
                            fontSize = 14.sp,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        val actionIconTint = scheme.onSurface.copy(alpha = if (isDark) 0.7f else 0.9f)
                        IconButton(
                            minHeight = 35.dp,
                            minWidth = 35.dp,
                            onClick = onRemove,
                            backgroundColor = scheme.secondaryContainer.copy(alpha = 0.8f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    modifier = Modifier.size(20.dp),
                                    imageVector = MiuixIcons.Delete,
                                    tint = actionIconTint,
                                    contentDescription = "移除",
                                )
                                Text(
                                    modifier = Modifier.padding(start = 4.dp, end = 3.dp),
                                    text = "移除",
                                    color = actionIconTint,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlModeSegmentedSlider(
    tabs: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    trackColor: Color,
    indicatorColor: Color,
    selectedContentColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val index = selectedIndex.coerceIn(0, tabs.lastIndex)
    val height = GlassSegmentedTabRowDefaults.Height
    val trackPadding = GlassSegmentedTabRowDefaults.TrackPadding
    val tabGap = GlassSegmentedTabRowDefaults.TabGap
    val trackShape = RoundedCornerShape(50)

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val gapPx = with(density) { tabGap.toPx() }
    val scope = rememberCoroutineScope()

    val trackWidthState = remember { mutableIntStateOf(0) }
    val indicatorLeft = remember { Animatable(0f) }
    val indicatorRight = remember { Animatable(0f) }
    val dragging = remember { mutableStateOf(false) }
    val pressed = remember { mutableStateOf(false) }
    var settleGeneration by remember { mutableIntStateOf(0) }
    val onSelectState by rememberUpdatedState(onSelect)
    val enabledState by rememberUpdatedState(enabled)

    val pressScale by animateFloatAsState(
        targetValue = if (pressed.value && enabled) 0.92f else 1f,
        animationSpec = if (pressed.value) {
            spring(dampingRatio = 0.78f, stiffness = 900f)
        } else {
            spring(dampingRatio = 0.68f, stiffness = 520f)
        },
        label = "segmented_pill_press_scale",
    )
    val effectiveIndicatorColor = if (pressed.value && enabled) {
        Color(
            red = (indicatorColor.red * 0.88f).coerceIn(0f, 1f),
            green = (indicatorColor.green * 0.88f).coerceIn(0f, 1f),
            blue = (indicatorColor.blue * 0.92f).coerceIn(0f, 1f),
            alpha = indicatorColor.alpha,
        )
    } else {
        indicatorColor
    }

    fun animateToSlot(newLeft: Float, newRight: Float) {
        if (indicatorLeft.targetValue == newLeft && indicatorRight.targetValue == newRight) return
        val movingRight = newLeft > indicatorLeft.value
        val leadingSpec = spring<Float>(dampingRatio = 0.86f, stiffness = 540f)
        val trailingSpec = spring<Float>(dampingRatio = 0.9f, stiffness = 360f)
        scope.launch {
            indicatorLeft.animateTo(newLeft, if (movingRight) trailingSpec else leadingSpec)
        }
        scope.launch {
            indicatorRight.animateTo(newRight, if (movingRight) leadingSpec else trailingSpec)
        }
    }

    LaunchedEffect(index, settleGeneration, tabs.size, gapPx) {
        snapshotFlow { trackWidthState.intValue }.collectLatest { width ->
            if (dragging.value || pressed.value || width <= 0) return@collectLatest
            val slot = ((width - gapPx * (tabs.size - 1)) / tabs.size).coerceAtLeast(0f)
            if (slot <= 0f) return@collectLatest
            val targetLeft = index * (slot + gapPx)
            val targetRight = targetLeft + slot
            if (indicatorRight.value <= indicatorLeft.value) {
                indicatorLeft.snapTo(targetLeft)
                indicatorRight.snapTo(targetRight)
            } else {
                animateToSlot(targetLeft, targetRight)
            }
        }
    }

    fun resolvePillRect(totalWidth: Float, totalHeight: Float): RoundRect {
        if (totalWidth <= 0f || totalHeight <= 0f) return RoundRect.Zero
        val rawLeft: Float
        val rawRight: Float
        if (indicatorRight.value <= indicatorLeft.value) {
            val slot = ((totalWidth - gapPx * (tabs.size - 1)) / tabs.size).coerceAtLeast(0f)
            rawLeft = (index * (slot + gapPx)).coerceIn(0f, totalWidth)
            rawRight = (rawLeft + slot).coerceIn(rawLeft, totalWidth)
        } else {
            rawLeft = indicatorLeft.value.coerceIn(0f, totalWidth)
            rawRight = indicatorRight.value.coerceIn(rawLeft, totalWidth)
        }
        // Uniformly inset top/bottom/left/right on press to match Miuix GlassSegmentedTabRow press feedback.
        val inset = ((1f - pressScale) * totalHeight * 0.5f).coerceAtLeast(0f)
        val left = (rawLeft + inset).coerceAtMost((rawLeft + rawRight) * 0.5f)
        val right = (rawRight - inset).coerceAtLeast(left)
        val top = inset.coerceAtMost(totalHeight * 0.5f)
        val bottom = (totalHeight - inset).coerceAtLeast(top)
        val radius = ((bottom - top) * 0.5f).coerceAtLeast(0f)
        return RoundRect(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            cornerRadius = CornerRadius(radius, radius),
        )
    }

    val labelStyle = MiuixTheme.textStyles.subtitle.copy(fontWeight = FontWeight.Medium)

    Box(
        modifier = modifier
            .height(height)
            .clip(trackShape)
            .drawBehind { drawRect(trackColor) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(trackPadding)
                .onSizeChanged { trackWidthState.intValue = it.width }
                .pointerInput(tabs.size, gapPx, layoutDirection) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!enabledState) return@awaitEachGesture
                        val width = size.width.toFloat()
                        val slot = ((width - gapPx * (tabs.size - 1)) / tabs.size).coerceAtLeast(0f)
                        if (width <= 0f || slot <= 0f) return@awaitEachGesture

                        fun logicalX(x: Float) = if (layoutDirection == LayoutDirection.Rtl) width - x else x
                        fun indexAt(x: Float): Int =
                            (x / (slot + gapPx)).toInt().coerceIn(0, tabs.lastIndex)

                        val downX = logicalX(down.position.x)
                        val downY = down.position.y
                        val startIdx = indexAt(downX)
                        val maxLeft = (width - slot).coerceAtLeast(0f)

                        var isHorizontalDrag = false
                        var grabOffset = Float.NaN
                        var currentChipLeft = (indicatorLeft.value).coerceIn(0f, maxLeft)
                        val tappedOutsidePill = downX < currentChipLeft || downX > currentChipLeft + slot

                        pressed.value = true
                        if (tappedOutsidePill) {
                            val pressedLeft = (startIdx * (slot + gapPx)).coerceIn(0f, maxLeft)
                            currentChipLeft = pressedLeft
                            animateToSlot(pressedLeft, pressedLeft + slot)
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break

                                if (!change.pressed) {
                                    if (change.changedToUp()) {
                                        val releaseIdx = if (isHorizontalDrag) {
                                            indexAt(currentChipLeft + slot * 0.5f)
                                        } else {
                                            startIdx
                                        }
                                        val targetLeft = releaseIdx * (slot + gapPx)
                                        dragging.value = false
                                        pressed.value = false
                                        animateToSlot(targetLeft, targetLeft + slot)
                                        onSelectState(releaseIdx)
                                        change.consume()
                                    }
                                    break
                                }

                                val curX = logicalX(change.position.x)
                                val curY = change.position.y
                                val dx = curX - downX
                                val dy = curY - downY

                                if (!isHorizontalDrag) {
                                    if (abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) {
                                        // Let LazyColumn scroll vertically.
                                        break
                                    }
                                    if (abs(dx) > viewConfiguration.touchSlop) {
                                        isHorizontalDrag = true
                                        dragging.value = true
                                        val anchorLeft = if (tappedOutsidePill) {
                                            (startIdx * (slot + gapPx)).coerceIn(0f, maxLeft)
                                        } else {
                                            currentChipLeft
                                        }
                                        grabOffset = (downX - anchorLeft).coerceIn(0f, slot)
                                    } else {
                                        continue
                                    }
                                }

                                currentChipLeft = (curX - grabOffset).coerceIn(0f, maxLeft)
                                val chipRight = currentChipLeft + slot
                                scope.launch {
                                    indicatorLeft.snapTo(currentChipLeft)
                                    indicatorRight.snapTo(chipRight)
                                }
                                change.consume()
                            }
                        } finally {
                            dragging.value = false
                            pressed.value = false
                            settleGeneration++
                        }
                    }
                },
        ) {
            // Layer 1: Unselected dark labels across the full track.
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(tabGap),
            ) {
                tabs.forEach { label ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = contentColor,
                            style = labelStyle,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Layer 2: Sliding blue capsule indicator with press compression feedback.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val rect = resolvePillRect(size.width, size.height)
                        val w = rect.width
                        val h = rect.height
                        if (w > 0f && h > 0f) {
                            drawRoundRect(
                                color = effectiveIndicatorColor,
                                topLeft = Offset(rect.left, rect.top),
                                size = Size(w, h),
                                cornerRadius = rect.topLeftCornerRadius,
                            )
                        }
                    },
            )

            // Layer 3: White labels clipped in real time to the exact sliding/pressed pill bounds.
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val rect = resolvePillRect(size.width, size.height)
                        if (rect.width > 0f && rect.height > 0f) {
                            val clip = Path().apply { addRoundRect(rect) }
                            clipPath(clip) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(tabGap),
            ) {
                tabs.forEach { label ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = selectedContentColor,
                            style = labelStyle,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberVolumeSliderColor(
    percent: Int,
    baseBlue: Color,
    isDark: Boolean,
): Color {
    val target = when {
        percent <= 60 -> baseBlue
        percent <= 80 -> if (isDark) Color(0xFFE6912E) else Color(0xFFEF8B1C)
        else -> if (isDark) Color(0xFFE55353) else Color(0xFFE5484D)
    }
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "volume_slider_tier_color",
    )
    return animated
}

@Composable
private fun SpaceBadge(
    userId: Int,
    enabled: Boolean,
) {
    val scheme = MiuixTheme.colorScheme
    val bgColor = if (enabled) scheme.tertiaryContainer else scheme.disabledSecondary
    val fgColor = if (enabled) scheme.onTertiaryContainer else scheme.disabledOnSurface

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "UID $userId",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = fgColor,
            maxLines = 1,
        )
    }
}

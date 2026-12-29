package com.thurscvc.perappvolume

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Filter
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.roundToInt

private enum class AppFilter {
    All,
    System,
    User,
}

private data class InstalledApp(
    val userId: Int,
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val isSystem: Boolean,
) {
    val appKey: String
        get() = PrefsKeys.appKey(packageName, userId)
}

@Composable
internal fun AddAppPage(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val background = MiuixTheme.colorScheme.surface
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val navigationBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = MiuixScrollBehavior(topAppBarState)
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
    val isContentScrolled by remember {
        derivedStateOf {
            scrollBehavior.state.collapsedFraction > 0.05f ||
                listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 4
        }
    }
    val filterAnchor = rememberGlassPopupAnchor()
    var showFilter by remember { mutableStateOf(false) }
    var pullDownOffsetPx by remember { mutableFloatStateOf(0f) }

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AppFilter.User) }
    var selectedSpaceIndex by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Set<String>>(emptySet()) }
    var mainApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var subspaceUsers by remember { mutableStateOf<List<SubspaceUser>>(emptyList()) }
    var subspaceApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    val subspaceIcons = remember { mutableStateMapOf<String, ImageBitmap>() }
    var loading by remember { mutableStateOf(true) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val showMessage = LocalShowMessage.current
    val systemMode = App.hasSystemScope
    val activeApps = App.activeApps
    val initialPinnedApps = remember { activeApps.toSet() }

    val spaces = remember(subspaceUsers) {
        listOf(SubspaceUser(0, "机主")) + subspaceUsers
    }
    val currentSpace = spaces.getOrElse(selectedSpaceIndex) { spaces.first() }

    LaunchedEffect(systemMode) {
        val localDeferred = async(Dispatchers.IO) { loadInstalledApps(context) }
        val subspaceDeferred = if (systemMode) {
            async(Dispatchers.IO) { SubspaceBridge.querySubspaces(context) }
        } else {
            null
        }

        val loadedMain = localDeferred.await()
        val mainIconMap = loadedMain.mapNotNull { app ->
            app.icon?.let { app.packageName to it }
        }.toMap()

        val snapshot = subspaceDeferred?.await()
        val loadedSubspaceUsers: List<SubspaceUser>
        val loadedSubspaceApps: List<InstalledApp>
        if (snapshot != null && snapshot.users.isNotEmpty()) {
            loadedSubspaceUsers = snapshot.users
            loadedSubspaceApps = snapshot.apps.map { info ->
                val mainIcon = mainIconMap[info.packageName]
                val cached = if (mainIcon == null) {
                    withContext(Dispatchers.IO) {
                        SubspaceBridge.loadCachedIcon(context, info.userId, info.packageName)
                    }
                } else {
                    null
                }
                val initialIcon = mainIcon ?: cached
                if (initialIcon != null) {
                    subspaceIcons[PrefsKeys.appKey(info.packageName, info.userId)] = initialIcon
                }
                InstalledApp(
                    userId = info.userId,
                    packageName = info.packageName,
                    label = info.label,
                    icon = initialIcon,
                    isSystem = info.isSystem,
                )
            }
        } else {
            loadedSubspaceUsers = emptyList()
            loadedSubspaceApps = emptyList()
        }

        // Publish main apps, subspaces, and loading flag together in one frame
        // so the list never flashes halfway down the screen beneath the spinner.
        mainApps = loadedMain
        subspaceUsers = loadedSubspaceUsers
        subspaceApps = loadedSubspaceApps
        loading = false
    }

    val currentSpaceApps = remember(currentSpace.userId, mainApps, subspaceApps) {
        if (currentSpace.userId == 0) {
            mainApps
        } else {
            subspaceApps.filter { it.userId == currentSpace.userId }
        }
    }

    val filteredApps = remember(query, currentSpaceApps, initialPinnedApps, filter) {
        val byType = when (filter) {
            AppFilter.All -> currentSpaceApps
            AppFilter.System -> currentSpaceApps.filter { it.isSystem }
            AppFilter.User -> currentSpaceApps.filterNot { it.isSystem }
        }
        val filtered = if (query.isBlank()) {
            byType
        } else {
            byType.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
        }

        filtered.sortedWith(
            compareByDescending<InstalledApp> {
                it.appKey in initialPinnedApps
            }.thenBy { it.label.lowercase() },
        )
    }

    // Lazily load missing icons for the visible secondary space without blocking UI.
    LaunchedEffect(currentSpace.userId, filteredApps) {
        val uid = currentSpace.userId
        if (uid <= 0 || filteredApps.isEmpty()) return@LaunchedEffect
        val missing = filteredApps
            .filter { subspaceIcons[it.appKey] == null }
            .map { it.packageName }
        if (missing.isEmpty()) return@LaunchedEffect
        SubspaceBridge.fetchIcons(
            context = context,
            userId = uid,
            packages = missing,
        ) { batch ->
            mainHandler.post {
                batch.forEach { (pkg, bmp) ->
                    subspaceIcons[PrefsKeys.appKey(pkg, uid)] = bmp
                }
            }
        }
    }

    fun requestScope(app: InstalledApp) {
        if (App.scope.contains(app.packageName) || app.packageName in pending) return

        pending = pending + app.packageName
        App.requestScope(
            app.packageName,
            object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(packages: List<String>) {
                    mainHandler.post {
                        pending = pending - app.packageName
                        App.refreshState()
                    }
                }

                override fun onScopeRequestFailed(message: String) {
                    mainHandler.post {
                        pending = pending - app.packageName
                        showMessage(message.ifBlank { "作用域请求失败" })
                    }
                }
            },
        )
    }

    val filterEntry = remember(filter) {
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = "全部应用",
                    selected = filter == AppFilter.All,
                    onClick = { filter = AppFilter.All },
                ),
                DropdownItem(
                    text = "系统应用",
                    selected = filter == AppFilter.System,
                    onClick = { filter = AppFilter.System },
                ),
                DropdownItem(
                    text = "用户应用",
                    selected = filter == AppFilter.User,
                    onClick = { filter = AppFilter.User },
                ),
            ),
        )
    }

    val isLargeScreen = LocalIsLargeScreen.current

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                AppTopBar(
                    title = "添加应用",
                    scrollBehavior = scrollBehavior,
                    background = background,
                    backdrop = backdrop,
                    isContentScrolled = isContentScrolled,
                    navigationIcon = {
                        AppTopBarIconButton(
                            onClick = onBack,
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = "返回",
                            )
                        }
                    },
                    actions = {
                        AppTopBarIconButton(
                            onClick = { showFilter = true },
                            modifier = Modifier.glassPopupAnchor(
                                anchor = filterAnchor,
                                cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                            ),
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Filter,
                                contentDescription = "筛选",
                                modifier = Modifier.glassPopupAnchorContent(filterAnchor),
                            )
                        }
                    },
                    bottomContent = {
                        CenteredMaxWidth(
                            maxWidth = if (isLargeScreen) 960.dp else Dp.Unspecified,
                        ) {
                            SearchField(
                                query = query,
                                onQueryChange = { query = it },
                                scrollBehavior = scrollBehavior,
                                listState = listState,
                                backdrop = backdrop,
                                pullDownOffsetPx = { pullDownOffsetPx },
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .background(background),
            ) {
                val useTwoColumns = (maxWidth - 24.dp) >= TWO_COLUMN_WIDTH_DP.dp
                val onToggleApp: (InstalledApp) -> Unit = { app ->
                    if (systemMode) {
                        if (App.prefs == null) {
                            showMessage("LSPosed 服务未连接")
                        } else if (activeApps.contains(app.appKey)) {
                            App.removeManagedApp(app.appKey)
                        } else {
                            App.addManagedApp(app.appKey)
                        }
                    } else {
                        when {
                            App.scope.contains(app.packageName) -> App.removeScope(app.packageName)
                            app.packageName in pending -> showMessage("正在等待 LSPosed 确认")
                            else -> requestScope(app)
                        }
                    }
                }

                AnimatedContent(
                    targetState = loading,
                    transitionSpec = {
                        if (!targetState) {
                            (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                                slideInVertically(
                                    animationSpec = tween(300, easing = FastOutSlowInEasing),
                                    initialOffsetY = { (it * 0.04f).roundToInt().coerceAtMost(72) },
                                )) togetherWith fadeOut(tween(150, easing = FastOutSlowInEasing))
                        } else {
                            fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        }
                    },
                    label = "add_app_list_appear",
                ) { isLoading ->
                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    top = innerPadding.calculateTopPadding() + 48.dp,
                                    bottom = navigationBottom + 24.dp,
                                ),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    } else {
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
                                start = 12.dp,
                                top = innerPadding.calculateTopPadding() + 4.dp,
                                end = 12.dp,
                                bottom = navigationBottom + 24.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (spaces.size > 1) {
                                item(key = "space_selector") {
                                    CenteredMaxWidth(
                                        maxWidth = if (isLargeScreen) 960.dp else Dp.Unspecified,
                                    ) {
                                        GlassSegmentedTabRow(
                                            tabs = spaces.map { it.label },
                                            selectedIndex = selectedSpaceIndex.coerceIn(0, spaces.lastIndex),
                                            onSelect = { idx ->
                                                selectedSpaceIndex = idx.coerceIn(0, spaces.lastIndex)
                                            },
                                            backdrop = backdrop,
                                            surfaceAlpha = 0f,
                                            stroke = null,
                                            shadow = null,
                                            trackColor = MiuixTheme.colorScheme.surfaceContainer,
                                            indicatorColor = if (isDark) {
                                                MiuixTheme.colorScheme.surfaceContainerHigh
                                            } else {
                                                MiuixTheme.colorScheme.surface
                                            },
                                            selectedContentColor = MiuixTheme.colorScheme.onSurface,
                                            contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }

                            if (filteredApps.isEmpty()) {
                                item(key = "empty_hint") {
                                    Text(
                                        text = if (currentSpace.userId > 0) {
                                            "未读取到该空间的应用，请先解锁进一次副空间后重试"
                                        } else {
                                            "没有找到应用"
                                        },
                                        fontSize = 14.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 24.dp),
                                    )
                                }
                            }

                            if (useTwoColumns) {
                                val rows = filteredApps.chunked(2)
                                items(rows, key = { row -> row.joinToString("|") { it.appKey } }) { rowApps ->
                                    CenteredMaxWidth(maxWidth = 960.dp) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            rowApps.forEach { app ->
                                                val checked = activeApps.contains(app.appKey) ||
                                                    (!systemMode && app.packageName in pending)
                                                val icon = if (app.userId == 0) {
                                                    app.icon
                                                } else {
                                                    subspaceIcons[app.appKey] ?: app.icon
                                                }
                                                Box(modifier = Modifier.weight(1f)) {
                                                    InstalledAppCard(
                                                        app = app,
                                                        icon = icon,
                                                        checked = checked,
                                                        onToggle = { onToggleApp(app) },
                                                    )
                                                }
                                            }
                                            if (rowApps.size == 1) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(filteredApps, key = { it.appKey }) { app ->
                                    CenteredMaxWidth(
                                        maxWidth = if (isLargeScreen) 640.dp else Dp.Unspecified,
                                    ) {
                                        val checked = activeApps.contains(app.appKey) ||
                                            (!systemMode && app.packageName in pending)
                                        val icon = if (app.userId == 0) {
                                            app.icon
                                        } else {
                                            subspaceIcons[app.appKey] ?: app.icon
                                        }

                                        InstalledAppCard(
                                            app = app,
                                            icon = icon,
                                            checked = checked,
                                            onToggle = { onToggleApp(app) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        GlassIconDropdownMenu(
            show = showFilter,
            onDismissRequest = { showFilter = false },
            anchor = filterAnchor,
            anchorContent = {
                Icon(
                    imageVector = MiuixIcons.Filter,
                    contentDescription = "筛选",
                )
            },
            entries = listOf(filterEntry),
            backdrop = backdrop,
            horizontalAlignment = Alignment.End,
        )
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    scrollBehavior: ScrollBehavior,
    listState: LazyListState,
    backdrop: Backdrop?,
    pullDownOffsetPx: () -> Float,
) {
    TopBarPinnedSurface(
        scrollBehavior = scrollBehavior,
        listState = listState,
        backdrop = backdrop,
        cornerRadius = 28.dp,
        pullDownOffsetPx = pullDownOffsetPx,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 12.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = MiuixIcons.Search,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 16.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                modifier = Modifier.weight(1f),
                decorationBox = { innerTextField ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                text = "搜索应用",
                                fontSize = 16.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        innerTextField()
                    }
                },
            )
        }
    }
}

@Composable
private fun InstalledAppCard(
    app: InstalledApp,
    icon: ImageBitmap?,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(16.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = onToggle,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(11.dp)),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainerHigh),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight(550),
                    maxLines = 1,
                )
                Text(
                    text = app.packageName,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }

            Checkbox(
                state = if (checked) ToggleableState.On else ToggleableState.Off,
                onClick = onToggle,
            )
        }
    }
}

private fun loadInstalledApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val iconSize = (44 * context.resources.displayMetrics.density).toInt()
    val launcherInfos = pm.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        0,
    ).mapNotNull { it.activityInfo?.applicationInfo }
    // ACTION_MAIN without a category also finds launcher-less system apps
    // such as Phone and the system launcher.
    val mainInfos = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN), 0)
        .mapNotNull { it.activityInfo?.applicationInfo }
    val allInfos = (launcherInfos + mainInfos).distinctBy { it.packageName }

    return allInfos
        .asSequence()
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .map { info ->
            val label = runCatching {
                pm.getApplicationLabel(info).toString()
            }.getOrDefault(info.packageName)
            val icon = runCatching {
                pm.getApplicationIcon(info).toImageBitmap(iconSize)
            }.getOrNull()
            val isSystem = (info.flags and (
                ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                )) != 0

            InstalledApp(0, info.packageName, label, icon, isSystem)
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}

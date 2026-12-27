package com.thurscvc.perappvolume

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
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

private enum class AppFilter {
    All,
    System,
    User,
}

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val isSystem: Boolean,
)

@Composable
internal fun AddAppPage(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val background = MiuixTheme.colorScheme.surface
    val navigationBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = MiuixScrollBehavior(topAppBarState)
    val backdrop = rememberLayerBackdrop(backgroundColor = background)
    val filterAnchor = rememberGlassPopupAnchor()
    var showFilter by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AppFilter.User) }
    var pending by remember { mutableStateOf<Set<String>>(emptySet()) }
    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val systemMode = App.hasSystemScope
    val activeApps = App.activeApps

    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            loadInstalledApps(context)
        }
        loading = false
    }

    val filteredApps = remember(query, installedApps, activeApps, pending, filter) {
        val byType = when (filter) {
            AppFilter.All -> installedApps
            AppFilter.System -> installedApps.filter { it.isSystem }
            AppFilter.User -> installedApps.filterNot { it.isSystem }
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
                activeApps.contains(it.packageName) || it.packageName in pending
            }.thenBy { it.label.lowercase() },
        )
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
                        Toast.makeText(
                            context,
                            message.ifBlank { "作用域请求失败" },
                            Toast.LENGTH_SHORT,
                        ).show()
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

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                AppTopBar(
                    title = "添加应用",
                    scrollBehavior = scrollBehavior,
                    background = background,
                    backdrop = backdrop,
                    navigationIcon = {
                        GlassIconButton(
                            onClick = onBack,
                            inheritTopBarMaterial = true,
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = "返回",
                            )
                        }
                    },
                    actions = {
                        GlassIconButton(
                            onClick = { showFilter = true },
                            inheritTopBarMaterial = true,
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
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .background(background),
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .scrollEndHaptic()
                        .overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        top = innerPadding.calculateTopPadding() + 12.dp,
                        end = 12.dp,
                        bottom = navigationBottom + 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        SearchField(
                            query = query,
                            onQueryChange = { query = it },
                        )
                    }

                    if (loading) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }
                    } else if (filteredApps.isEmpty()) {
                        item {
                            Text(
                                text = "没有找到应用",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                            )
                        }
                    }

                    items(filteredApps, key = { it.packageName }) { app ->
                        val checked = activeApps.contains(app.packageName) ||
                            (!systemMode && app.packageName in pending)

                        InstalledAppCard(
                            app = app,
                            checked = checked,
                            onToggle = {
                                if (systemMode) {
                                    if (App.prefs == null) {
                                        Toast.makeText(
                                            context,
                                            "LSPosed 服务未连接",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        return@InstalledAppCard
                                    }
                                    if (activeApps.contains(app.packageName)) {
                                        App.removeManagedApp(app.packageName)
                                    } else {
                                        App.addManagedApp(app.packageName)
                                    }
                                } else {
                                    when {
                                        App.scope.contains(app.packageName) -> {
                                            App.removeScope(app.packageName)
                                        }

                                        app.packageName in pending -> {
                                            Toast.makeText(
                                                context,
                                                "正在等待 LSPosed 确认",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }

                                        else -> requestScope(app)
                                    }
                                }
                            },
                        )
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
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 28.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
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
            if (app.icon != null) {
                Image(
                    bitmap = app.icon,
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
                        .clip(RoundedCornerShape(11.dp)),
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

            InstalledApp(info.packageName, label, icon, isSystem)
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}

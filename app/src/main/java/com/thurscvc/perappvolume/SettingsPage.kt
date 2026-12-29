package com.thurscvc.perappvolume

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.roundToInt

@Composable
internal fun SettingsPage(
    bottomSpace: Dp,
    popupBackdrop: Backdrop?,
    bottomBarStyle: Int,
    onBottomBarStyleChange: (Int) -> Unit,
    classicBottomBarBlur: Boolean,
    onClassicBottomBarBlurChange: (Boolean) -> Unit,
    topBarBlurEnabled: Boolean,
    onTopBarBlurChange: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    val context = LocalContext.current
    val background = MiuixTheme.colorScheme.surface
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = background)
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
    val uiPrefs = remember { UiPrefs.get(context) }
    val remotePrefs = App.prefs
    val hasSystemScope = App.hasSystemScope

    var hideIcon by remember {
        mutableStateOf(uiPrefs.getBoolean(UiPrefs.HIDE_ICON, false))
    }
    var globalLockEnabled by remember(remotePrefs) {
        mutableStateOf(remotePrefs?.getBoolean(PrefsKeys.GLOBAL_LOCK_ENABLED, false) ?: false)
    }
    var globalLockPercent by remember(remotePrefs) {
        mutableIntStateOf(
            remotePrefs?.getInt(PrefsKeys.GLOBAL_LOCK_PERCENT, PrefsKeys.DEFAULT_PERCENT)
                ?.coerceIn(0, 100)
                ?: PrefsKeys.DEFAULT_PERCENT,
        )
    }
    var globalPerAppPriority by remember(remotePrefs) {
        mutableStateOf(
            remotePrefs?.getBoolean(PrefsKeys.GLOBAL_LOCK_PER_APP_PRIORITY, true) ?: true,
        )
    }
    var globalLockMedia by remember(remotePrefs) {
        mutableStateOf(remotePrefs?.getBoolean(PrefsKeys.GLOBAL_LOCK_MEDIA, true) ?: true)
    }
    var globalLockRing by remember(remotePrefs) {
        mutableStateOf(remotePrefs?.getBoolean(PrefsKeys.GLOBAL_LOCK_RING, false) ?: false)
    }
    var globalLockNotification by remember(remotePrefs) {
        mutableStateOf(remotePrefs?.getBoolean(PrefsKeys.GLOBAL_LOCK_NOTIFICATION, false) ?: false)
    }
    var globalLockAlarm by remember(remotePrefs) {
        mutableStateOf(remotePrefs?.getBoolean(PrefsKeys.GLOBAL_LOCK_ALARM, false) ?: false)
    }

    val bottomBarOptions = remember {
        listOf("经典样式", "iOS 液态玻璃", "OS4 液态玻璃")
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "设置",
                scrollBehavior = scrollBehavior,
                background = background,
                backdrop = pageBackdrop,
                isContentScrolled = isContentScrolled,
            )
        },
        popupHost = {},
        containerColor = Color.Transparent,
    ) { innerPadding ->
        val isLargeScreen = LocalIsLargeScreen.current
        val useRail = LocalUseNavigationRail.current
        val railStartInset = LocalRailStartInset.current()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(background),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = railStartInset + 12.dp,
                    top = innerPadding.calculateTopPadding() + 12.dp,
                    end = 12.dp,
                    bottom = bottomSpace,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (hasSystemScope) {
                    item {
                        CenteredMaxWidth(maxWidth = if (isLargeScreen) 680.dp else Dp.Unspecified) {
                            Column {
                                SectionTitle("模块")
                                Spacer(modifier = Modifier.height(8.dp))
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column {
                                        SwitchPreference(
                                            title = "全局音量锁定",
                                            summary = "使用单一滑块统一锁定手机指定音量通道",
                                            checked = globalLockEnabled,
                                            onCheckedChange = { value ->
                                                globalLockEnabled = value
                                                remotePrefs?.edit()
                                                    ?.putBoolean(PrefsKeys.GLOBAL_LOCK_ENABLED, value)
                                                    ?.putInt(PrefsKeys.GLOBAL_LOCK_PERCENT, globalLockPercent)
                                                    ?.putBoolean(
                                                        PrefsKeys.GLOBAL_LOCK_PER_APP_PRIORITY,
                                                        globalPerAppPriority,
                                                    )
                                                    ?.putBoolean(PrefsKeys.GLOBAL_LOCK_MEDIA, globalLockMedia)
                                                    ?.putBoolean(PrefsKeys.GLOBAL_LOCK_RING, globalLockRing)
                                                    ?.putBoolean(
                                                        PrefsKeys.GLOBAL_LOCK_NOTIFICATION,
                                                        globalLockNotification,
                                                    )
                                                    ?.putBoolean(PrefsKeys.GLOBAL_LOCK_ALARM, globalLockAlarm)
                                                    ?.apply()
                                            },
                                        )
                                        AnimatedVisibility(visible = globalLockEnabled) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = "目标音量",
                                                        fontSize = 17.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        text = "$globalLockPercent%",
                                                        fontSize = 14.sp,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(12.dp))
                                                val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
                                                Slider(
                                                    value = globalLockPercent.toFloat(),
                                                    onValueChange = {
                                                        val next = it.roundToInt().coerceIn(0, 100)
                                                        if (next != globalLockPercent) {
                                                            globalLockPercent = next
                                                            remotePrefs?.edit()
                                                                ?.putInt(PrefsKeys.GLOBAL_LOCK_PERCENT, next)
                                                                ?.apply()
                                                        }
                                                    },
                                                    onValueChangeFinished = {
                                                        remotePrefs?.edit()
                                                            ?.putInt(
                                                                PrefsKeys.GLOBAL_LOCK_PERCENT,
                                                                globalLockPercent,
                                                            )
                                                            ?.apply()
                                                    },
                                                    valueRange = 0f..100f,
                                                    colors = SliderDefaults.sliderColors(
                                                        foregroundColor = rememberVolumeSliderColor(
                                                            percent = globalLockPercent,
                                                            baseBlue = MiuixTheme.colorScheme.primary,
                                                            isDark = isDark,
                                                        ),
                                                    ),
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                            SwitchPreference(
                                                title = "单应用配置优先",
                                                summary = "已配置的应用按自身规则生效，关闭则全局强制覆盖一切",
                                                checked = globalPerAppPriority,
                                                onCheckedChange = { value ->
                                                    globalPerAppPriority = value
                                                    remotePrefs?.edit()
                                                        ?.putBoolean(
                                                            PrefsKeys.GLOBAL_LOCK_PER_APP_PRIORITY,
                                                            value,
                                                        )
                                                        ?.apply()
                                                },
                                            )
                                            Text(
                                                text = "参与锁定的音量通道",
                                                fontSize = 14.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                modifier = Modifier.padding(
                                                    start = 16.dp,
                                                    end = 16.dp,
                                                    top = 8.dp,
                                                    bottom = 4.dp,
                                                ),
                                            )
                                            GlobalChannelCheckRow(
                                                title = "媒体音量",
                                                checked = globalLockMedia,
                                                onToggle = { value ->
                                                    globalLockMedia = value
                                                    remotePrefs?.edit()
                                                        ?.putBoolean(PrefsKeys.GLOBAL_LOCK_MEDIA, value)
                                                        ?.apply()
                                                },
                                            )
                                            GlobalChannelCheckRow(
                                                title = "铃声音量",
                                                summary = "锁至 0% 时系统可能自动切为静音/震动",
                                                checked = globalLockRing,
                                                onToggle = { value ->
                                                    globalLockRing = value
                                                    remotePrefs?.edit()
                                                        ?.putBoolean(PrefsKeys.GLOBAL_LOCK_RING, value)
                                                        ?.apply()
                                                },
                                            )
                                            GlobalChannelCheckRow(
                                                title = "通知音量",
                                                checked = globalLockNotification,
                                                onToggle = { value ->
                                                    globalLockNotification = value
                                                    remotePrefs?.edit()
                                                        ?.putBoolean(
                                                            PrefsKeys.GLOBAL_LOCK_NOTIFICATION,
                                                            value,
                                                        )
                                                        ?.apply()
                                                },
                                            )
                                            GlobalChannelCheckRow(
                                                title = "闹钟音量",
                                                summary = "锁至 0% 可能导致闹钟无声，请谨慎开启",
                                                checked = globalLockAlarm,
                                                onToggle = { value ->
                                                    globalLockAlarm = value
                                                    remotePrefs?.edit()
                                                        ?.putBoolean(PrefsKeys.GLOBAL_LOCK_ALARM, value)
                                                        ?.apply()
                                                },
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                }

                item {
                    CenteredMaxWidth(maxWidth = if (isLargeScreen) 680.dp else Dp.Unspecified) {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "系统框架模式（推荐）：在 LSPosed 勾选「系统框架」并重启，支持音量锁死、全局锁定、多空间控制且无需目标应用音量权限\n应用作用域模式：未勾选系统框架时使用，仅展示该模式下稳定的基础音量控制功能",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                item {
                    CenteredMaxWidth(maxWidth = if (isLargeScreen) 680.dp else Dp.Unspecified) {
                        Column {
                            SectionTitle("主题")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column {
                                    GlassDropdownPreference(
                                        title = "底栏样式",
                                        summary = if (isLargeScreen) {
                                            "大屏下经典样式自动显示左侧边栏，液态玻璃样式居中悬浮"
                                        } else {
                                            null
                                        },
                                        items = bottomBarOptions,
                                        selectedIndex = bottomBarStyle.coerceIn(0, bottomBarOptions.lastIndex),
                                        backdrop = popupBackdrop,
                                        onSelectedIndexChange = { index ->
                                            onBottomBarStyleChange(index)
                                            uiPrefs.edit()
                                                .putInt(UiPrefs.BOTTOM_BAR_STYLE, index)
                                                .apply()
                                        },
                                    )
                                    AnimatedVisibility(
                                        visible = bottomBarStyle == UiPrefs.BOTTOM_BAR_CLASSIC && !useRail,
                                    ) {
                                        SwitchPreference(
                                            title = "底栏模糊",
                                            checked = classicBottomBarBlur,
                                            onCheckedChange = { value ->
                                                onClassicBottomBarBlurChange(value)
                                                uiPrefs.edit()
                                                    .putBoolean(UiPrefs.CLASSIC_BOTTOM_BAR_BLUR, value)
                                                    .apply()
                                            },
                                        )
                                    }
                                    SwitchPreference(
                                        title = "顶栏模糊",
                                        summary = "开启后使用渐进式玻璃模糊顶栏",
                                        checked = topBarBlurEnabled,
                                        onCheckedChange = { value ->
                                            onTopBarBlurChange(value)
                                            uiPrefs.edit()
                                                .putBoolean(UiPrefs.TOP_BAR_BLUR, value)
                                                .apply()
                                        },
                                    )
                                    SwitchPreference(
                                        title = "隐藏桌面图标",
                                        checked = hideIcon,
                                        onCheckedChange = { value ->
                                            hideIcon = value
                                            uiPrefs.edit()
                                                .putBoolean(UiPrefs.HIDE_ICON, value)
                                                .apply()
                                            App.setLauncherVisible(context, !value)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    CenteredMaxWidth(maxWidth = if (isLargeScreen) 680.dp else Dp.Unspecified) {
                        Column {
                            SectionTitle("关于")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(modifier = Modifier.fillMaxWidth()) {
                                ArrowPreference(
                                    title = "模块信息",
                                    onClick = onAbout,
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
private fun GlobalChannelCheckRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onToggle(!checked) },
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
            )
            if (!summary.isNullOrEmpty()) {
                Text(
                    text = summary,
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Checkbox(
            state = if (checked) ToggleableState.On else ToggleableState.Off,
            onClick = { onToggle(!checked) },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.subtitle.copy(fontSize = 15.sp),
        color = MiuixTheme.colorScheme.onBackgroundVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
    )
}

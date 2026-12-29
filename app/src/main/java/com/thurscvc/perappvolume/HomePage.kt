package com.thurscvc.perappvolume

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.HighlightOff
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun HomePage(
    bottomSpace: Dp,
) {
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
    val isContentScrolled by remember {
        derivedStateOf {
            scrollBehavior.state.collapsedFraction > 0.05f ||
                listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 4
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "音量控制",
                scrollBehavior = scrollBehavior,
                background = background,
                backdrop = backdrop,
                isContentScrolled = isContentScrolled,
            )
        },
        popupHost = {},
        containerColor = Color.Transparent,
    ) { innerPadding ->
        val isLargeScreen = LocalIsLargeScreen.current
        val railStartInset = LocalRailStartInset.current()
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(background),
        ) {
            val contentWidth = (maxWidth - railStartInset - 24.dp).coerceAtLeast(0.dp)
            val useTwoColumns = contentWidth >= TWO_COLUMN_WIDTH_DP.dp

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
                if (useTwoColumns) {
                    item {
                        CenteredMaxWidth(maxWidth = 920.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ActivationCard(App.framework)
                                    ModuleInfoCard()
                                }
                                DeviceInfoCard(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    item {
                        if (isLargeScreen) {
                            CenteredMaxWidth(maxWidth = 640.dp) {
                                ActivationCard(App.framework)
                            }
                        } else {
                            ActivationCard(App.framework)
                        }
                    }
                    item {
                        if (isLargeScreen) {
                            CenteredMaxWidth(maxWidth = 640.dp) {
                                InfoCard()
                            }
                        } else {
                            InfoCard()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivationCard(info: FrameworkInfo?) {
    val active = info != null
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val showMessage = LocalShowMessage.current

    val targetContainer = when {
        active && dark -> Color(0xFF1A3825)
        active -> Color(0xFFDFFAE4)
        dark -> Color(0xFF310808)
        else -> Color(0xFFF8E2E2)
    }
    val container by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(250),
        label = "activation_container",
    )
    val textColor = MiuixTheme.colorScheme.onSurfaceContainer
    val iconColor by animateColorAsState(
        targetValue = if (active) Color(0xFF36D167) else Color(0xFFF72727),
        animationSpec = tween(250),
        label = "activation_icon",
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(
            color = container,
            contentColor = textColor,
        ),
        pressFeedbackType = PressFeedbackType.Tilt,
        showIndication = true,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            App.refreshState()
            val message = when {
                !active -> "请在 LSPosed 中启用模块后重启"
                App.hasSystemScope -> "当前：系统框架模式（${App.activeApps.size} 个应用）"
                else -> "当前：应用作用域模式（${App.activeApps.size} 个应用）"
            }
            showMessage(message)
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clipToBounds(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(27.dp, 31.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Icon(
                    imageVector = if (active) {
                        Icons.Rounded.CheckCircleOutline
                    } else {
                        Icons.Rounded.HighlightOff
                    },
                    contentDescription = null,
                    modifier = Modifier.size(110.dp),
                    tint = iconColor,
                )
            }

            if (info != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Text(
                        text = "API ${info.api}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                Column {
                    val modeLabel = if (App.hasSystemScope) "系统框架" else "应用作用域"
                    Text(
                        text = if (active) "已激活 「$modeLabel」" else "未激活",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                    )
                    Spacer(modifier = Modifier.height(1.dp))

                    if (info != null) {
                        val moduleVersion = remember {
                            runCatching {
                                val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                                "${pkgInfo.versionName ?: "-"} (${pkgInfo.longVersionCode})"
                            }.getOrNull() ?: "-"
                        }
                        Text(
                            text = moduleVersion,
                            fontSize = 15.sp,
                            color = textColor,
                        )
                    } else {
                        Text(
                            text = "LSPosed 未连接",
                            fontSize = 15.sp,
                            color = textColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCard() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DeviceInfoCard(modifier = Modifier.fillMaxWidth())
        ModuleInfoCard(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun DeviceInfoCard(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            InfoText(
                icon = Icons.Rounded.Smartphone,
                title = "设备型号",
                content = Build.MODEL.ifBlank { "-" },
            )
            InfoText(
                icon = Icons.Rounded.Android,
                title = "系统版本",
                content = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            )
            InfoText(
                icon = Icons.Rounded.Fingerprint,
                title = "系统版本号",
                content = Build.VERSION.INCREMENTAL.ifBlank { "-" },
            )
            InfoText(
                icon = Icons.Rounded.Memory,
                title = "架构",
                content = Build.SUPPORTED_ABIS.firstOrNull() ?: "-",
                bottomPadding = 0.dp,
            )
        }
    }
}

@Composable
private fun ModuleInfoCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember {
        runCatching {
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            "${pkgInfo.versionName ?: "-"} (${pkgInfo.longVersionCode})"
        }.getOrNull() ?: "-"
    }

    Card(
        modifier = modifier,
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            InfoText(
                icon = Icons.Rounded.LocalOffer,
                title = "模块版本",
                content = version,
            )
            InfoText(
                icon = Icons.Rounded.Apps,
                title = "受控应用",
                content = App.activeApps.size.toString(),
            )
            InfoText(
                icon = Icons.Rounded.Code,
                title = "包名",
                content = context.packageName,
                bottomPadding = 0.dp,
            )
        }
    }
}

@Composable
private fun InfoText(
    icon: ImageVector,
    title: String,
    content: String,
    bottomPadding: Dp = 24.dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = bottomPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            modifier = Modifier
                .padding(end = 12.dp)
                .size(24.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
        Column {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = content,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

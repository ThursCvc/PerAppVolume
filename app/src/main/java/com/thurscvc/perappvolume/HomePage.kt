package com.thurscvc.perappvolume

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun HomePage(
    modifier: Modifier,
    scrollBehavior: ScrollBehavior,
    topPadding: Dp,
    bottomSpace: Dp,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .scrollEndHaptic()
            .overScrollVertical()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(
            start = 12.dp,
            top = topPadding + 12.dp,
            end = 12.dp,
            bottom = bottomSpace,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ActivationCard(App.framework)
        }
        item {
            InfoCard()
        }
    }
}

@Composable
private fun ActivationCard(info: FrameworkInfo?) {
    val active = info != null
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    val targetContainer = when {
        active && dark -> Color(0xFF17351F)
        active -> Color(0xFFDDFAE4)
        dark -> Color(0xFF310808)
        else -> Color(0xFFF8E2E2)
    }
    val container by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(250),
        label = "activation_container",
    )
    val textColor = MiuixTheme.colorScheme.onSurface
    val iconColor by animateColorAsState(
        targetValue = if (active) Color(0xFF36D267) else Color(0xFFF72727),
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
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            App.refreshState()
            val message = when {
                !active -> "请在 LSPosed 中启用模块后重启"
                App.hasSystemScope -> "当前：系统框架模式（${App.activeApps.size} 个应用）"
                else -> "当前：应用作用域模式（${App.activeApps.size} 个应用）"
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp)
                .clipToBounds(),
        ) {
            Icon(
                imageVector = if (active) {
                    Icons.Rounded.CheckCircleOutline
                } else {
                    Icons.Rounded.Cancel
                },
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 36.dp, y = 28.dp)
                    .size(120.dp),
                tint = iconColor.copy(alpha = 0.9f),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Text(
                    text = if (active) "已激活" else "未激活",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                )
                Spacer(modifier = Modifier.height(2.dp))

                if (info != null) {
                    val moduleVersion = remember {
                        runCatching {
                            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                            "${pkgInfo.versionName ?: "-"} (${pkgInfo.longVersionCode})"
                        }.getOrNull() ?: "-"
                    }
                    Text(
                        text = moduleVersion,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "API ${info.api} · ${if (App.hasSystemScope) "系统框架" else "应用作用域"}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                    )
                } else {
                    Text(
                        text = "LSPosed 未连接",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoCard() {
    val context = LocalContext.current
    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "-"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            InfoText("设备型号", Build.MODEL.ifBlank { "-" })
            InfoText(
                "系统版本",
                "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            )
            InfoText("系统版本号", Build.VERSION.INCREMENTAL.ifBlank { "-" })
            InfoText("架构", Build.SUPPORTED_ABIS.firstOrNull() ?: "-")
            InfoText("模块版本", version)
            InfoText("受控应用", App.activeApps.size.toString())
            InfoText("包名", context.packageName, bottomPadding = 0.dp)
        }
    }
}

@Composable
private fun InfoText(
    title: String,
    content: String,
    bottomPadding: Dp = 24.dp,
) {
    Text(
        text = title,
        fontSize = 17.sp,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.onSurface,
    )
    Text(
        text = content,
        fontSize = 14.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(top = 2.dp, bottom = bottomPadding),
    )
}

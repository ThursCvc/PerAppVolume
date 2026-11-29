package com.thurscvc.perappvolume

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SettingsPage(
    modifier: Modifier,
    topPadding: Dp,
    bottomSpace: Dp,
    glassEnabled: Boolean,
    onGlassChange: (Boolean) -> Unit,
    topBarBlur: Boolean,
    onTopBarBlurChange: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    val context = LocalContext.current
    val uiPrefs = remember { UiPrefs.get(context) }

    var hideIcon by remember {
        mutableStateOf(uiPrefs.getBoolean(UiPrefs.HIDE_ICON, false))
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 12.dp,
            top = topPadding + 12.dp,
            end = 12.dp,
            bottom = bottomSpace,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                SectionTitle("模块")
                Spacer(modifier = Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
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

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "使用步骤：在 LSPosed 中授权应用，再到音量配置调节\n功能介绍：为每个应用单独设置进入时的媒体音量，也可记住应用内调整过的音量",
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        item {
            Column {
                SectionTitle("主题")
                Spacer(modifier = Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        SwitchPreference(
                            title = "OS4风格底栏",
                            checked = glassEnabled,
                            onCheckedChange = { value ->
                                onGlassChange(value)
                                uiPrefs.edit()
                                    .putBoolean(UiPrefs.GLASS, value)
                                    .apply()
                            },
                        )
                        SwitchPreference(
                            title = "顶栏渐进式模糊",
                            checked = topBarBlur,
                            onCheckedChange = { value ->
                                onTopBarBlurChange(value)
                                uiPrefs.edit()
                                    .putBoolean(UiPrefs.TOP_BAR_BLUR, value)
                                    .apply()
                            },
                        )
                    }
                }
            }
        }

        item {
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

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.subtitle.copy(fontSize = 15.sp),
        color = MiuixTheme.colorScheme.onBackgroundVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
    )
}

package com.thurscvc.perappvolume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.state.ToggleableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.AddCircle
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.roundToInt

private data class ScopedApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
)

@Composable
internal fun ConfigPage(
    modifier: Modifier,
    scrollBehavior: ScrollBehavior,
    topPadding: Dp,
    bottomSpace: Dp,
    refreshKey: Int,
    onAddApp: () -> Unit,
) {
    val context = LocalContext.current
    val activeApps = App.activeApps
    val density = LocalDensity.current
    val iconSizePx = with(density) { 40.dp.roundToPx() }
    val rememberedUpdates = remember { mutableStateMapOf<String, Int>() }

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

    val apps = remember(activeApps, iconSizePx) {
        val packageManager = context.packageManager
        activeApps.map { packageName ->
            val applicationInfo = runCatching {
                packageManager.getApplicationInfo(packageName, 0)
            }.getOrNull()

            val label = applicationInfo?.let {
                runCatching {
                    packageManager.getApplicationLabel(it).toString()
                }.getOrNull()
            } ?: packageName

            val icon = runCatching {
                packageManager.getApplicationIcon(packageName).toImageBitmap(iconSizePx)
            }.getOrNull()

            ScopedApp(packageName, label, icon)
        }.sortedBy { it.label }
    }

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
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(16.dp),
                pressFeedbackType = PressFeedbackType.Sink,
                showIndication = true,
                onClick = onAddApp,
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
                            fontWeight = FontWeight(550),
                        )
                        Text(
                            text = "从已安装应用中选择",
                            fontSize = 12.sp,
                            fontWeight = FontWeight(550),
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

        items(apps, key = { it.packageName }) { app ->
            AppVolumeCard(
                app = app,
                refreshKey = refreshKey,
                rememberedUpdate = rememberedUpdates[app.packageName],
                onRememberedCleared = { rememberedUpdates.remove(app.packageName) },
            )
        }
    }
}

@Composable
private fun AppVolumeCard(
    app: ScopedApp,
    refreshKey: Int,
    rememberedUpdate: Int?,
    onRememberedCleared: () -> Unit,
) {
    val prefs = App.prefs
    val key = PrefsKeys.volumeKey(app.packageName)
    val enabledKey = PrefsKeys.appEnabledKey(app.packageName)

    val context = LocalContext.current
    var percent by remember(app.packageName, prefs, refreshKey) {
        val remembered = if (prefs?.getBoolean(PrefsKeys.rememberKey(app.packageName), false) == true) {
            RememberStore.get(context, app.packageName)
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
    var appEnabled by remember(app.packageName, prefs, refreshKey) {
        mutableStateOf(prefs?.getBoolean(enabledKey, true) ?: true)
    }
    var rememberEnabled by remember(app.packageName, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.rememberKey(app.packageName), false) ?: false,
        )
    }
    var readOnBackground by remember(app.packageName, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.backgroundReadKey(app.packageName), false) ?: false,
        )
    }
    var restoreOnExit by remember(app.packageName, prefs, refreshKey) {
        mutableStateOf(
            prefs?.getBoolean(PrefsKeys.restoreKey(app.packageName), false) ?: false,
        )
    }
    val displayPercent = if (rememberEnabled && rememberedUpdate in 0..100) {
        rememberedUpdate ?: percent
    } else {
        percent
    }

    val titleColor by animateColorAsState(
        targetValue = if (appEnabled) {
            MiuixTheme.colorScheme.onSurface
        } else {
            MiuixTheme.colorScheme.disabledOnSurface
        },
        animationSpec = tween(180),
        label = "card_title_color",
    )
    val secondaryColor by animateColorAsState(
        targetValue = if (appEnabled) {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        } else {
            MiuixTheme.colorScheme.disabledOnSurface
        },
        animationSpec = tween(180),
        label = "card_secondary_color",
    )
    val iconAlpha by animateFloatAsState(
        targetValue = if (appEnabled) 1f else 0.38f,
        animationSpec = tween(180),
        label = "card_icon_alpha",
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(
            start = 16.dp,
            top = 20.dp,
            end = 16.dp,
            bottom = 20.dp,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
                            .background(MiuixTheme.colorScheme.surfaceContainerHigh),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        fontSize = 18.sp,
                        fontWeight = FontWeight(550),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.packageName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight(550),
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = "$displayPercent%",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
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
            }

            Spacer(modifier = Modifier.height(20.dp))

            Slider(
                value = displayPercent.toFloat(),
                onValueChange = {
                    val value = it.roundToInt().coerceIn(0, 100)
                    if (value == percent) return@Slider
                    percent = value
                    onRememberedCleared()

                    // Persist during the drag as well. If the slider's
                    // onValueChangeFinished callback is not delivered, the
                    // hook would otherwise keep using the old value.
                    val editor = prefs?.edit()
                    if (editor != null) {
                        editor.putInt(key, value)
                        editor.remove(PrefsKeys.rememberedValueKey(app.packageName))
                        editor.apply()
                        RememberStore.remove(context, app.packageName)
                    }
                },
                onValueChangeFinished = {
                    val editor = prefs?.edit()
                    if (editor != null) {
                        editor.putInt(key, percent)
                        editor.apply()
                    }
                },
                valueRange = 0f..100f,
                enabled = appEnabled && !rememberEnabled,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (rememberEnabled) {
                    "滑块会跟随应用内调整的音量变化"
                } else {
                    "打开应用时使用此音量"
                },
                fontSize = 12.sp,
                color = if (appEnabled && !rememberEnabled) {
                    secondaryColor
                } else {
                    MiuixTheme.colorScheme.disabledOnSurface
                },
            )

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "记住应用音量",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight(550),
                        color = titleColor,
                    )
                    Text(
                        text = "再次进入时恢复上次在应用内调整的音量",
                        fontSize = 12.sp,
                        color = secondaryColor,
                    )
                }
                Checkbox(
                    state = if (rememberEnabled) ToggleableState.On else ToggleableState.Off,
                    enabled = appEnabled,
                    onClick = {
                        if (appEnabled) {
                            val value = !rememberEnabled
                            rememberEnabled = value
                            val editor = prefs?.edit()
                            if (editor != null) {
                                editor.putBoolean(PrefsKeys.rememberKey(app.packageName), value)
                                if (value) {
                                    // Enabling remember requires reading the
                                    // remembered value on background return.
                                    readOnBackground = true
                                    editor.putBoolean(
                                        PrefsKeys.backgroundReadKey(app.packageName),
                                        true,
                                    )
                                    val remembered = rememberedUpdate
                                        ?.takeIf { it in 0..100 }
                                        ?: RememberStore.get(context, app.packageName)
                                    if (remembered in 0..100) {
                                        percent = remembered
                                        editor.putInt(key, remembered)
                                    }
                                } else {
                                    val current = displayPercent
                                    percent = current
                                    editor.putInt(key, current)
                                    editor.remove(PrefsKeys.rememberedValueKey(app.packageName))
                                    onRememberedCleared()
                                    RememberStore.remove(context, app.packageName)
                                }
                                editor.apply()
                            }
                        }
                    },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            val childEnabled = appEnabled && !rememberEnabled
            val childTitleColor by animateColorAsState(
                targetValue = if (childEnabled) titleColor else MiuixTheme.colorScheme.disabledOnSurface,
                animationSpec = tween(180),
                label = "child_title_color",
            )
            val childSecondaryColor by animateColorAsState(
                targetValue = if (childEnabled) secondaryColor else MiuixTheme.colorScheme.disabledOnSurface,
                animationSpec = tween(180),
                label = "child_secondary_color",
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "切回应用时重新应用音量",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight(550),
                        color = childTitleColor,
                    )
                    Text(
                        text = "从最近任务进入时重新读取音量配置",
                        fontSize = 12.sp,
                        color = childSecondaryColor,
                    )
                }
                Checkbox(
                    state = if (readOnBackground) ToggleableState.On else ToggleableState.Off,
                    enabled = childEnabled,
                    onClick = {
                        if (childEnabled) {
                            val value = !readOnBackground
                            readOnBackground = value
                            prefs?.edit()
                                ?.putBoolean(PrefsKeys.backgroundReadKey(app.packageName), value)
                                ?.apply()
                        }
                    },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "退出后恢复原音量",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight(550),
                        color = titleColor,
                    )
                    Text(
                        text = "离开应用后还原系统音量",
                        fontSize = 12.sp,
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
                                ?.putBoolean(PrefsKeys.restoreKey(app.packageName), value)
                                ?.apply()
                        }
                    },
                )
            }
        }
    }
}



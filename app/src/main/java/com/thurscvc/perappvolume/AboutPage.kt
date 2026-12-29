package com.thurscvc.perappvolume

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.onEach
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun AboutPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scheme = MiuixTheme.colorScheme
    val background = scheme.surface
    val isDark = scheme.background.luminance() < 0.5f
    val topBarBlurEnabled = LocalTopBarBlurEnabled.current
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    val lazyListState = rememberLazyListState()
    val barBlurBackdrop = rememberLayerBackdrop(backgroundColor = background)
    val auroraBackdrop = rememberLayerBackdrop(backgroundColor = background)
    val showMessage = LocalShowMessage.current

    var logoHeightPx by remember { mutableIntStateOf(0) }
    var showDonateDialog by remember { mutableStateOf(false) }

    val scrollProgress by remember {
        derivedStateOf {
            if (logoHeightPx <= 0) {
                0f
            } else {
                val index = lazyListState.firstVisibleItemIndex
                val offset = lazyListState.firstVisibleItemScrollOffset
                if (index > 0) 1f else (offset.toFloat() / logoHeightPx).coerceIn(0f, 1f)
            }
        }
    }
    val topBarTitleAlpha by remember {
        derivedStateOf { ((scrollProgress - 0.35f) / 0.65f).coerceIn(0f, 1f) }
    }
    val normalTopBarColor by animateColorAsState(
        targetValue = if (scrollProgress >= 0.98f) background else Color.Transparent,
        animationSpec = tween(180),
        label = "about_normal_topbar_color",
    )

    val appIcon = remember {
        context.packageManager.getApplicationIcon(context.packageName).toImageBitmap(256)
    }
    val versionName = remember {
        runCatching {
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            "${pkgInfo.versionName ?: "3.0.0"} (${pkgInfo.longVersionCode})"
        }.getOrNull() ?: "3.0.0"
    }

    val logoBlend = remember(isDark) {
        if (isDark) {
            listOf(
                BlendColorEntry(Color(0xe6a1a1a1), BlurBlendMode.ColorDodge),
                BlendColorEntry(Color(0x4de6e6e6), BlurBlendMode.LinearLight),
                BlendColorEntry(Color(0xff1af500), BlurBlendMode.Lab),
            )
        } else {
            listOf(
                BlendColorEntry(Color(0xcc4a4a4a), BlurBlendMode.ColorBurn),
                BlendColorEntry(Color(0xff4f4f4f), BlurBlendMode.LinearLight),
                BlendColorEntry(Color(0xff1af200), BlurBlendMode.Lab),
            )
        }
    }

    // KernelSU-style 3-stage logo parallax & fade tracking.
    var logoHeightDp by remember { mutableStateOf(160.dp) }
    var logoAreaY by remember { mutableFloatStateOf(0f) }
    var iconY by remember { mutableFloatStateOf(0f) }
    var projectNameY by remember { mutableFloatStateOf(0f) }
    var versionCodeY by remember { mutableFloatStateOf(0f) }
    var initialLogoAreaY by remember { mutableFloatStateOf(0f) }

    var iconProgress by remember { mutableFloatStateOf(0f) }
    var projectNameProgress by remember { mutableFloatStateOf(0f) }
    var versionCodeProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(lazyListState) {
        snapshotFlow { lazyListState.firstVisibleItemScrollOffset }
            .onEach { offset ->
                if (lazyListState.firstVisibleItemIndex > 0) {
                    if (iconProgress != 1f) iconProgress = 1f
                    if (projectNameProgress != 1f) projectNameProgress = 1f
                    if (versionCodeProgress != 1f) versionCodeProgress = 1f
                    return@onEach
                }

                if (initialLogoAreaY == 0f && logoAreaY > 0f) {
                    initialLogoAreaY = logoAreaY
                }
                val refLogoAreaY = if (initialLogoAreaY > 0f) initialLogoAreaY else logoAreaY

                val stage1TotalLength = refLogoAreaY - versionCodeY
                val stage2TotalLength = versionCodeY - projectNameY
                val stage3TotalLength = projectNameY - iconY

                val versionCodeDelay = stage1TotalLength * 0.5f
                versionCodeProgress = ((offset.toFloat() - versionCodeDelay) / (stage1TotalLength - versionCodeDelay).coerceAtLeast(1f))
                    .coerceIn(0f, 1f)
                projectNameProgress = ((offset.toFloat() - stage1TotalLength) / stage2TotalLength.coerceAtLeast(1f))
                    .coerceIn(0f, 1f)
                iconProgress = ((offset.toFloat() - stage1TotalLength - stage2TotalLength) / stage3TotalLength.coerceAtLeast(1f))
                    .coerceIn(0f, 1f)
            }
            .collect { }
    }

    Scaffold(
        topBar = {
            if (topBarBlurEnabled && isRuntimeShaderSupported()) {
                GlassTopAppBar(
                    backdrop = barBlurBackdrop,
                    progressiveBlur = true,
                    expandable = false,
                    title = "模块信息",
                    scrollBehavior = scrollBehavior,
                    titleAlpha = { topBarTitleAlpha },
                    backgroundAlpha = { if (scrollProgress >= 0.99f) 1f else 0f },
                    isContentScrolled = lazyListState.canScrollBackward,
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
                )
            } else {
                TopAppBar(
                    title = "模块信息",
                    expandable = false,
                    color = normalTopBarColor,
                    titleColor = scheme.onBackground.copy(alpha = topBarTitleAlpha),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = "返回",
                            )
                        }
                    },
                )
            }
        },
        containerColor = Color.Transparent,
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(barBlurBackdrop)
                .background(background),
        ) {
            val viewportHeight = maxHeight
            val topPadding = padding.calculateTopPadding()
            val bottomPadding = padding.calculateBottomPadding()

            // Animated HyperOS aurora background that smoothly fades out as you scroll down.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(auroraBackdrop),
            ) {
                HyperOsAuroraBackground(
                    modifier = Modifier.fillMaxSize(),
                    alpha = { 1f - scrollProgress },
                )
            }

            // Fixed hero header behind the scrollable list (matches KernelSU AboutMiuix layout & sizes).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topPadding + 40.dp + 52.dp)
                    .onSizeChanged { size ->
                        with(density) { logoHeightDp = size.height.toDp() }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(88.dp)
                        .clipToBounds()
                        .graphicsLayer {
                            clip = true
                            shape = RoundedCornerShape(24.dp)
                            alpha = 1f - iconProgress
                            scaleX = 1f - (iconProgress * 0.05f)
                            scaleY = 1f - (iconProgress * 0.05f)
                        }
                        .onGloballyPositioned { coordinates ->
                            if (iconY != 0f) return@onGloballyPositioned
                            iconY = coordinates.positionInWindow().y + coordinates.size.height
                        },
                ) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }

                Text(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 5.dp)
                        .onGloballyPositioned { coordinates ->
                            if (projectNameY != 0f) return@onGloballyPositioned
                            projectNameY = coordinates.positionInWindow().y + coordinates.size.height
                        }
                        .graphicsLayer {
                            alpha = 1f - projectNameProgress
                            scaleX = 1f - (projectNameProgress * 0.05f)
                            scaleY = 1f - (projectNameProgress * 0.05f)
                        }
                        .then(
                            if (isRuntimeShaderSupported()) {
                                Modifier.textureBlur(
                                    backdrop = auroraBackdrop,
                                    shape = RoundedCornerShape(0.dp),
                                    blurRadius = 150f,
                                    colors = BlurColors(blendColors = logoBlend),
                                    contentBlendMode = BlendMode.DstIn,
                                    enabled = true,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    text = "音量控制",
                    color = scheme.onBackground,
                    fontWeight = FontWeight.Bold,
                    fontSize = 35.sp,
                )

                Text(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = 1f - versionCodeProgress
                            scaleX = 1f - (versionCodeProgress * 0.05f)
                            scaleY = 1f - (versionCodeProgress * 0.05f)
                        }
                        .onGloballyPositioned { coordinates ->
                            if (versionCodeY != 0f) return@onGloballyPositioned
                            versionCodeY = coordinates.positionInWindow().y + coordinates.size.height
                        },
                    color = scheme.onSurfaceVariantSummary,
                    text = versionName,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }

            // Scrollable cards gliding smoothly over the hero section.
            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = topPadding,
                    bottom = bottomPadding + 24.dp,
                ),
            ) {
                item(key = "logoSpacer") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(logoHeightDp + 52.dp + 40.dp + 126.dp)
                            .onSizeChanged { size ->
                                logoHeightPx = size.height
                            }
                            .onGloballyPositioned { coordinates ->
                                logoAreaY = coordinates.positionInWindow().y + coordinates.size.height
                            },
                    )
                }

                item(key = "aboutContent") {
                    val isLargeScreen = LocalIsLargeScreen.current
                    val cardColor = GlassCardDefaults.color()
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isLargeScreen) Modifier.widthIn(max = 640.dp) else Modifier,
                                )
                                .heightIn(min = (viewportHeight - topPadding - bottomPadding - 24.dp).coerceAtLeast(0.dp))
                                .padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                        Column {
                            AboutSectionTitle("开发者")
                            Spacer(modifier = Modifier.height(8.dp))
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                colors = GlassCardDefaults.colors(color = cardColor),
                            ) {
                                ArrowPreference(
                                    title = "ThursCvc",
                                    summary = "GitHub 主页",
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("https://github.com/ThursCvc"),
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                        }

                        Column {
                            AboutSectionTitle("项目")
                            Spacer(modifier = Modifier.height(8.dp))
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                colors = GlassCardDefaults.colors(color = cardColor),
                            ) {
                                ArrowPreference(
                                    title = "PerAppVolume",
                                    summary = "GitHub 项目地址",
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("https://github.com/ThursCvc/PerAppVolume"),
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                        }

                        Column {
                            AboutSectionTitle("参考项目")
                            Spacer(modifier = Modifier.height(8.dp))
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                colors = GlassCardDefaults.colors(color = cardColor),
                            ) {
                                Column {
                                    ArrowPreference(
                                        title = "Miuix",
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse("https://github.com/compose-miuix-ui/miuix"),
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                    ArrowPreference(
                                        title = "KernelSU",
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse("https://github.com/tiann/KernelSU"),
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                    ArrowPreference(
                                        title = "AndroidLiquidGlass",
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse("https://github.com/Kyant0/AndroidLiquidGlass"),
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        Column {
                            AboutSectionTitle("支持")
                            Spacer(modifier = Modifier.height(8.dp))
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                colors = GlassCardDefaults.colors(color = cardColor),
                            ) {
                                ArrowPreference(
                                    title = "请作者喝杯咖啡",
                                    summary = "模块完全免费开源，欢迎随缘赞赏",
                                    onClick = { showDonateDialog = true },
                                )
                            }
                        }
                        }
                    }
                }
            }

            OverlayDialog(
                show = showDonateDialog,
                title = "支持开发",
                summary = "模块完全免费开源，如果对你有帮助，欢迎微信扫码赞赏",
                largeScreen = LocalIsLargeScreen.current,
                onDismissRequest = { showDonateDialog = false },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Image(
                        painter = painterResource(R.drawable.donate_wechat_qr),
                        contentDescription = "微信赞赏码",
                        modifier = Modifier
                            .widthIn(max = 260.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp)),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(
                            text = "关闭",
                            onClick = { showDonateDialog = false },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = "保存到相册",
                            onClick = {
                                val saved = saveDonateQrToGallery(context)
                                showMessage(
                                    if (saved) "赞赏码已保存到相册" else "保存失败，请直接截图",
                                )
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private fun saveDonateQrToGallery(context: Context): Boolean = runCatching {
    val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.donate_wechat_qr)
        ?: return false
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "PerAppVolume_Donate_QR.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(
            MediaStore.Images.Media.RELATIVE_PATH,
            "${Environment.DIRECTORY_PICTURES}/PerAppVolume",
        )
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: return false
    try {
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                throw IllegalStateException("compress failed")
            }
        } ?: throw IllegalStateException("openOutputStream null")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    } catch (t: Throwable) {
        resolver.delete(uri, null, null)
        throw t
    } finally {
        bitmap.recycle()
    }
}.getOrDefault(false)

@Composable
private fun AboutSectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.subtitle.copy(fontSize = 15.sp),
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
    )
}

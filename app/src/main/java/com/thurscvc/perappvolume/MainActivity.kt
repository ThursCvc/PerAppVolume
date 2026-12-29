package com.thurscvc.perappvolume

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.thurscvc.perappvolume.liquid.FloatingBottomBar
import com.thurscvc.perappvolume.liquid.FloatingBottomBarItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.rememberGlassNavigationRailState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

private sealed interface Route : NavKey {
    data object Main : Route
    data object AddApp : Route
    data object About : Route
}

internal val LocalShowMessage = compositionLocalOf<(String) -> Unit> { {} }

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val controller = remember {
                ThemeController(ColorSchemeMode.System)
            }

            MiuixTheme(controller = controller) {
                VolumeApp()
            }
        }
    }
}

@Composable
private fun VolumeApp() {
    val context = LocalContext.current
    val uiPrefs = remember { UiPrefs.get(context) }
    val background = MiuixTheme.colorScheme.surface

    var refreshKey by remember { mutableIntStateOf(0) }
    var configScrollToTopKey by remember { mutableIntStateOf(0) }
    var bottomBarStyle by remember {
        mutableIntStateOf(UiPrefs.getBottomBarStyle(uiPrefs))
    }
    var classicBottomBarBlur by remember {
        mutableStateOf(uiPrefs.getBoolean(UiPrefs.CLASSIC_BOTTOM_BAR_BLUR, false))
    }
    var topBarBlurEnabled by remember {
        mutableStateOf(uiPrefs.getBoolean(UiPrefs.TOP_BAR_BLUR, false))
    }

    val backStack = remember { navBackStackOf(Route.Main) }
    var lastRoute by remember { mutableStateOf<NavKey?>(Route.Main) }
    val currentRoute = backStack.lastOrNull()
    LaunchedEffect(currentRoute) {
        if (lastRoute == Route.AddApp && currentRoute == Route.Main) {
            configScrollToTopKey++
        }
        lastRoute = currentRoute
    }

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeLastOrNull()
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshKey++
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(refreshKey) {
        App.refreshState()
    }

    val bottomBackdrop = rememberLayerBackdrop(backgroundColor = background)
    val isLargeScreen = rememberIsLargeScreen()
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val useNavigationRail = isLargeScreen && bottomBarStyle == UiPrefs.BOTTOM_BAR_CLASSIC
    val navRailState = rememberGlassNavigationRailState(
        initialExpanded = uiPrefs.getBoolean(UiPrefs.NAV_RAIL_EXPANDED, screenWidthDp >= 840),
    )
    LaunchedEffect(navRailState.expanded) {
        uiPrefs.edit().putBoolean(UiPrefs.NAV_RAIL_EXPANDED, navRailState.expanded).apply()
    }
    val railStartInset: () -> Dp = remember(useNavigationRail, navRailState) {
        {
            if (useNavigationRail) {
                (GlassNavigationRailDefaults.Margin + GlassNavigationRailDefaults.ExpandedWidth) *
                    navRailState.progress
            } else {
                0.dp
            }
        }
    }
    val railCenterObstructionStart: () -> Dp = remember(useNavigationRail, navRailState) {
        {
            if (useNavigationRail && !navRailState.expanded && navRailState.collapsedWidth > 0.dp) {
                navRailState.collapsedStart
            } else {
                Dp.Unspecified
            }
        }
    }
    val navigationBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val contentBottom = navigationBottom + when {
        useNavigationRail -> 16.dp
        bottomBarStyle == UiPrefs.BOTTOM_BAR_CLASSIC -> 80.dp
        else -> 96.dp
    }
    val systemCornerRadius = rememberNavSystemCornerRadius()
    val navCornerRadius = if (systemCornerRadius > 0.dp) {
        systemCornerRadius
    } else {
        28.dp
    }

    val tabs = remember { listOf("首页", "配置", "设置") }
    val icons = remember { listOf(MiuixIcons.Home, MiuixIcons.Tune, MiuixIcons.Settings) }
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val coroutineScope = rememberCoroutineScope()
    val navItems = remember(tabs, icons) {
        tabs.mapIndexed { index, label ->
            GlassNavigationItem(icons[index], label)
        }
    }
    var selectedPage by remember { mutableIntStateOf(0) }
    var pendingTab by remember { mutableStateOf<Int?>(null) }

    // Keep indicator responsive to swipes without flickering through
    // intermediate pages during programmatic tab jumps (e.g. 0 -> 2).
    LaunchedEffect(pagerState) {
        snapshotFlow { Triple(pagerState.settledPage, pagerState.targetPage, pagerState.isScrollInProgress) }
            .distinctUntilChanged()
            .collect { (settled, target, scrolling) ->
                val pending = pendingTab
                if (pending != null) {
                    if (settled == pending || (!scrolling && target == pending)) {
                        pendingTab = null
                        selectedPage = settled
                    } else if (scrolling && target != pending) {
                        // User interrupted the programmatic jump with a gesture.
                        pendingTab = null
                        selectedPage = target
                    }
                } else {
                    selectedPage = target
                }
            }
    }

    val selectTab: (Int) -> Unit = { index ->
        if (index != selectedPage || pendingTab != null) {
            selectedPage = index
            pendingTab = index
            coroutineScope.launch {
                pagerState.animateScrollToPage(
                    page = index,
                    animationSpec = spring(
                        stiffness = Spring.StiffnessMediumLow,
                        dampingRatio = Spring.DampingRatioNoBouncy,
                    ),
                )
            }
        }
    }

    val openAddApp: () -> Unit = {
        if (backStack.lastOrNull() != Route.AddApp) {
            backStack.add(Route.AddApp)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var snackbarJob by remember { mutableStateOf<Job?>(null) }
    val showMessage: (String) -> Unit = { message ->
        snackbarJob?.cancel()
        snackbarJob = coroutineScope.launch {
            snackbarHostState.newestSnackbarData()?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }
    val snackbarBottom = if (backStack.lastOrNull() == Route.Main) {
        contentBottom + 8.dp
    } else {
        navigationBottom + 16.dp
    }

    CompositionLocalProvider(
        LocalTopBarBlurEnabled provides topBarBlurEnabled,
        LocalShowMessage provides showMessage,
        LocalIsLargeScreen provides isLargeScreen,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(background),
        ) {
            NavDisplay(
                backStack = backStack,
                onBack = {
                    if (backStack.size > 1) backStack.removeLastOrNull()
                },
                transition = NavTransitions.MiuixDefault,
                effects = NavDisplayEffects(
                    cornerClipRadius = navCornerRadius,
                    dimAmount = 0.5f,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                entry<Route.Main> {
                    CompositionLocalProvider(
                        LocalUseNavigationRail provides useNavigationRail,
                        LocalRailStartInset provides railStartInset,
                        LocalRailCenterObstructionStart provides railCenterObstructionStart,
                    ) {
                        Scaffold(
                            containerColor = Color.Transparent,
                        ) { _ ->
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .layerBackdrop(bottomBackdrop)
                                        .background(background),
                                ) {
                                    HorizontalPager(
                                        state = pagerState,
                                        modifier = Modifier.fillMaxSize(),
                                    ) { page ->
                                        when (page) {
                                            0 -> HomePage(
                                                bottomSpace = contentBottom + 12.dp,
                                            )

                                            1 -> ConfigPage(
                                                bottomSpace = contentBottom + 12.dp,
                                                refreshKey = refreshKey,
                                                scrollToTopKey = configScrollToTopKey,
                                                onAddApp = openAddApp,
                                            )

                                            else -> SettingsPage(
                                                bottomSpace = contentBottom + 12.dp,
                                                popupBackdrop = bottomBackdrop.takeIf { isRuntimeShaderSupported() },
                                                bottomBarStyle = bottomBarStyle,
                                                onBottomBarStyleChange = { bottomBarStyle = it },
                                                classicBottomBarBlur = classicBottomBarBlur,
                                                onClassicBottomBarBlurChange = { classicBottomBarBlur = it },
                                                topBarBlurEnabled = topBarBlurEnabled,
                                                onTopBarBlurChange = { topBarBlurEnabled = it },
                                                onAbout = {
                                                    if (backStack.lastOrNull() != Route.About) {
                                                        backStack.add(Route.About)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }

                                if (useNavigationRail) {
                                    GlassNavigationRail(
                                        items = navItems,
                                        selectedIndex = selectedPage,
                                        onSelect = selectTab,
                                        backdrop = bottomBackdrop.takeIf { isRuntimeShaderSupported() },
                                        state = navRailState,
                                        expandContentDescription = "展开侧边栏",
                                        collapseContentDescription = "收起侧边栏",
                                    )
                                } else {
                                    AnimatedContent(
                                        targetState = bottomBarStyle,
                                        transitionSpec = {
                                            (fadeIn(tween(200)) + slideInVertically { it / 3 }) togetherWith
                                                (fadeOut(tween(150)) + slideOutVertically { it / 3 })
                                        },
                                        modifier = Modifier.align(Alignment.BottomCenter),
                                        label = "bottom_bar_style",
                                    ) { style ->
                                        when (style) {
                                            UiPrefs.BOTTOM_BAR_IOS -> {
                                                val bottomPadding = if (navigationBottom != 0.dp) {
                                                    8.dp + navigationBottom
                                                } else {
                                                    28.dp
                                                }
                                                FloatingBottomBar(
                                                    modifier = Modifier
                                                        .widthIn(max = 400.dp)
                                                        .pointerInput(Unit) { detectTapGestures { } }
                                                        .padding(start = 28.dp, end = 28.dp, bottom = bottomPadding),
                                                    selectedIndex = selectedPage,
                                                    onSelected = selectTab,
                                                    backdrop = bottomBackdrop,
                                                    tabsCount = tabs.size,
                                                    isBlurEnabled = isRuntimeShaderSupported(),
                                                ) { activateTab ->
                                                    tabs.forEachIndexed { index, label ->
                                                        FloatingBottomBarItem(
                                                            selected = selectedPage == index,
                                                            onClick = { activateTab(index) },
                                                            modifier = Modifier.defaultMinSize(minWidth = 80.dp),
                                                        ) {
                                                            Icon(
                                                                imageVector = icons[index],
                                                                contentDescription = label,
                                                            )
                                                            Text(
                                                                text = label,
                                                                fontSize = 11.sp,
                                                                lineHeight = 14.sp,
                                                                maxLines = 1,
                                                                softWrap = false,
                                                                overflow = TextOverflow.Visible,
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            UiPrefs.BOTTOM_BAR_OS4 -> {
                                                GlassNavigationBar(
                                                    items = navItems,
                                                    selectedIndex = selectedPage,
                                                    onSelect = selectTab,
                                                    backdrop = bottomBackdrop.takeIf { isRuntimeShaderSupported() },
                                                    modifier = Modifier
                                                        .pointerInput(Unit) { detectTapGestures { } }
                                                        .width(248.dp),
                                                )
                                            }

                                            else -> {
                                                val blurActive = classicBottomBarBlur && isRuntimeShaderSupported()
                                                val barColor = if (blurActive) Color.Transparent else background
                                                Box(
                                                    modifier = Modifier
                                                        .then(
                                                            if (blurActive) {
                                                                Modifier.textureBlur(
                                                                    backdrop = bottomBackdrop,
                                                                    shape = RectangleShape,
                                                                    blurRadius = 25f,
                                                                    colors = BlurDefaults.blurColors(
                                                                        blendColors = listOf(
                                                                            BlendColorEntry(color = background.copy(alpha = 0.8f)),
                                                                        ),
                                                                    ),
                                                                )
                                                            } else {
                                                                Modifier
                                                            },
                                                        )
                                                        .background(barColor)
                                                        .pointerInput(Unit) { detectTapGestures { } },
                                                ) {
                                                    NavigationBar(
                                                        color = barColor,
                                                        showDivider = true,
                                                    ) {
                                                        tabs.forEachIndexed { index, label ->
                                                            NavigationBarItem(
                                                                selected = selectedPage == index,
                                                                onClick = { selectTab(index) },
                                                                icon = icons[index],
                                                                label = label,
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
                    }
                }

                entry<Route.AddApp> {
                    AddAppPage(onBack = { backStack.removeLastOrNull() })
                }

                entry<Route.About> {
                    AboutPage(onBack = { backStack.removeLastOrNull() })
                }
            }

            SnackbarHost(
                state = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 480.dp)
                    .padding(horizontal = 12.dp)
                    .padding(bottom = snackbarBottom),
            )
        }
    }
}

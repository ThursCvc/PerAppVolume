package com.thurscvc.perappvolume

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Tune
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
    var glassEnabled by remember {
        mutableStateOf(uiPrefs.getBoolean(UiPrefs.GLASS, true))
    }

    val backStack = remember { navBackStackOf(Route.Main) }

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeLastOrNull()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val homeBarState = rememberTopAppBarState()
    val configBarState = rememberTopAppBarState()
    val settingsBarState = rememberTopAppBarState()
    val homeBehavior = MiuixScrollBehavior(homeBarState)
    val configBehavior = MiuixScrollBehavior(configBarState)
    val settingsBehavior = MiuixScrollBehavior(settingsBarState)
    val pageScrollBehaviors = remember(homeBehavior, configBehavior, settingsBehavior) {
        listOf(homeBehavior, configBehavior, settingsBehavior)
    }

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
        App.refreshScope()
    }

    val backdrop = rememberLayerBackdrop(backgroundColor = background)
    val navigationBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val contentBottom = navigationBottom + if (glassEnabled) 96.dp else 80.dp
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

    // Keep indicator/title responsive to swipes without flickering through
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

    val title = when (selectedPage) {
        0 -> "音量控制"
        1 -> "音量配置"
        else -> "设置"
    }

    val openAddApp: () -> Unit = {
        if (backStack.lastOrNull() != Route.AddApp) {
            backStack.add(Route.AddApp)
        }
    }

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
                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        topBar = {
                            AppTopBar(
                                title = title,
                                scrollBehavior = pageScrollBehaviors[selectedPage],
                                background = background,
                                backdrop = backdrop,
                                actions = {
                                    AnimatedVisibility(
                                        visible = selectedPage == 1,
                                        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.85f),
                                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.85f),
                                    ) {
                                        GlassIconButton(
                                            onClick = openAddApp,
                                            inheritTopBarMaterial = true,
                                            backdrop = backdrop,
                                        ) {
                                            Icon(
                                                imageVector = MiuixIcons.Add,
                                                contentDescription = "添加应用",
                                            )
                                        }
                                    }
                                },
                            )
                        },
                        containerColor = Color.Transparent,
                    ) { innerPadding ->
                        // Only the scrollable content lives inside layerBackdrop so
                        // GlassTopAppBar and GlassNavigationBar never sample themselves.
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .layerBackdrop(backdrop)
                                .background(background),
                        ) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                            ) { page ->
                                when (page) {
                                    0 -> HomePage(
                                        modifier = Modifier,
                                        scrollBehavior = pageScrollBehaviors[page],
                                        topPadding = innerPadding.calculateTopPadding(),
                                        bottomSpace = contentBottom + 12.dp,
                                    )

                                    1 -> ConfigPage(
                                        modifier = Modifier,
                                        scrollBehavior = pageScrollBehaviors[page],
                                        topPadding = innerPadding.calculateTopPadding(),
                                        bottomSpace = contentBottom + 12.dp,
                                        refreshKey = refreshKey,
                                        onAddApp = openAddApp,
                                    )

                                    else -> SettingsPage(
                                        modifier = Modifier,
                                        scrollBehavior = pageScrollBehaviors[page],
                                        topPadding = innerPadding.calculateTopPadding(),
                                        bottomSpace = contentBottom + 12.dp,
                                        glassEnabled = glassEnabled,
                                        onGlassChange = { glassEnabled = it },
                                        onAbout = {
                                            if (backStack.lastOrNull() != Route.About) {
                                                backStack.add(Route.About)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = glassEnabled,
                        transitionSpec = {
                            (fadeIn(tween(200)) + slideInVertically { it / 3 }) togetherWith
                                (fadeOut(tween(150)) + slideOutVertically { it / 3 })
                        },
                        modifier = Modifier.align(Alignment.BottomCenter),
                        label = "bottom_bar_style",
                    ) { useGlass ->
                        if (useGlass) {
                            Box(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                GlassNavigationBar(
                                    items = navItems,
                                    selectedIndex = selectedPage,
                                    onSelect = selectTab,
                                    backdrop = backdrop,
                                    modifier = Modifier.widthIn(max = 420.dp),
                                )
                            }
                        } else {
                            NavigationBar(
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

            entry<Route.AddApp> {
                AddAppPage(onBack = { backStack.removeLastOrNull() })
            }

            entry<Route.About> {
                AboutPage(onBack = { backStack.removeLastOrNull() })
            }
        }
    }
}

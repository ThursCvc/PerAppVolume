package com.thurscvc.perappvolume

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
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
    val pageScrollBehaviors = listOf(
        MiuixScrollBehavior(homeBarState),
        MiuixScrollBehavior(configBarState),
        MiuixScrollBehavior(settingsBarState),
    )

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
    val contentBottom = navigationBottom + 96.dp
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

    // Bottom-bar selection has its own animation. It changes immediately on
    // a tab click, and after a swipe settles; it is not driven by every
    // pager scroll frame.
    LaunchedEffect(pagerState.settledPage) {
        selectedPage = pagerState.settledPage
    }

    val title = when (selectedPage) {
        0 -> "音量控制"
        1 -> "音量配置"
        else -> "设置"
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(backdrop)
                            .background(background),
                    ) {
                        Scaffold(
                            topBar = {
                                AppTopBar(
                                    title = title,
                                    scrollBehavior = pageScrollBehaviors[selectedPage],
                                    background = background,
                                )
                            },
                            containerColor = Color.Transparent,
                        ) { innerPadding ->
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                            ) { page ->
                                val contentModifier = Modifier.nestedScroll(
                                    pageScrollBehaviors[page].nestedScrollConnection,
                                )
                                when (page) {
                                    0 -> HomePage(
                                        modifier = contentModifier,
                                        topPadding = innerPadding.calculateTopPadding(),
                                        bottomSpace = contentBottom + 12.dp,
                                    )

                                    1 -> ConfigPage(
                                        modifier = contentModifier,
                                        topPadding = innerPadding.calculateTopPadding(),
                                        bottomSpace = contentBottom + 12.dp,
                                        refreshKey = refreshKey,
                                        onAddApp = {
                                            if (backStack.lastOrNull() != Route.AddApp) {
                                                backStack.add(Route.AddApp)
                                            }
                                        },
                                    )

                                    else -> SettingsPage(
                                        modifier = contentModifier,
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

                }

                if (glassEnabled) {
                    GlassNavigationBar(
                        items = navItems,
                        selectedIndex = selectedPage,
                        onSelect = { index ->
                            selectedPage = index
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(index)
                            }
                        },
                        backdrop = backdrop,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                } else {
                    NavigationBar(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        showDivider = true,
                    ) {
                        tabs.forEachIndexed { index, label ->
                            NavigationBarItem(
                                selected = selectedPage == index,
                                onClick = {
                                    selectedPage = index
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(index)
                                    }
                                },
                                icon = icons[index],
                                label = label,
                            )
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

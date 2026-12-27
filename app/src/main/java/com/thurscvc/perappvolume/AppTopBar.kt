package com.thurscvc.perappvolume

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppTopBar(
    title: String,
    scrollBehavior: ScrollBehavior,
    background: Color,
    backdrop: Backdrop? = null,
    isContentScrolled: Boolean? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    if (backdrop != null && isContentScrolled != null) {
        GlassTopAppBar(
            title = title,
            isContentScrolled = isContentScrolled,
            largeTitle = title,
            backdrop = backdrop,
            progressiveBlur = true,
            bandBrush = GlassTopAppBarDefaults.bandBrush(background),
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon ?: {},
            actions = actions ?: {},
        )
    } else if (backdrop != null) {
        GlassTopAppBar(
            title = title,
            largeTitle = title,
            backdrop = backdrop,
            progressiveBlur = true,
            bandBrush = GlassTopAppBarDefaults.bandBrush(background),
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon ?: {},
            actions = actions ?: {},
        )
    } else if (navigationIcon != null) {
        TopAppBar(
            title = title,
            largeTitle = title,
            color = background,
            titleColor = MiuixTheme.colorScheme.onBackground,
            largeTitleColor = MiuixTheme.colorScheme.onBackground,
            titlePadding = 16.dp,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions ?: {},
        )
    } else {
        TopAppBar(
            title = title,
            largeTitle = title,
            color = background,
            titleColor = MiuixTheme.colorScheme.onBackground,
            largeTitleColor = MiuixTheme.colorScheme.onBackground,
            titlePadding = 16.dp,
            scrollBehavior = scrollBehavior,
            actions = actions ?: {},
        )
    }
}

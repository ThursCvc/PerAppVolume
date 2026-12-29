package com.thurscvc.perappvolume

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.glass.glassShadow
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal val LocalTopBarBlurEnabled = staticCompositionLocalOf { false }

@Composable
internal fun AppTopBarIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalTopBarBlurEnabled.current) {
        GlassIconButton(
            onClick = onClick,
            inheritTopBarMaterial = true,
            modifier = modifier,
            content = content,
        )
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
internal fun TopBarPinnedSurface(
    scrollBehavior: ScrollBehavior,
    listState: LazyListState,
    backdrop: Backdrop?,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    pullDownOffsetPx: () -> Float = { 0f },
    insideMargin: PaddingValues = PaddingValues(16.dp),
    pressFeedbackType: PressFeedbackType = PressFeedbackType.None,
    showIndication: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val translatedModifier = modifier.graphicsLayer {
        translationY = pullDownOffsetPx().coerceAtLeast(0f)
    }
    val useGlass = LocalTopBarBlurEnabled.current && backdrop != null && isRuntimeShaderSupported()
    if (!useGlass) {
        if (onClick != null) {
            Card(
                modifier = translatedModifier,
                cornerRadius = cornerRadius,
                insideMargin = insideMargin,
                pressFeedbackType = pressFeedbackType,
                showIndication = showIndication,
                onClick = onClick,
                content = content,
            )
        } else {
            Card(
                modifier = translatedModifier,
                cornerRadius = cornerRadius,
                insideMargin = insideMargin,
                content = content,
            )
        }
        return
    }

    val density = LocalDensity.current
    val rampPx = with(density) { GlassTopAppBarDefaults.RampDistance.toPx() }
    val glassProgress by remember(scrollBehavior, listState, rampPx) {
        derivedStateOf {
            val listRamp = if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / rampPx).coerceIn(0f, 1f)
            }
            val collapsed = scrollBehavior.state.collapsedFraction.takeUnless { it.isNaN() } ?: 0f
            maxOf(listRamp, collapsed).coerceIn(0f, 1f)
        }
    }
    val shape = remember(cornerRadius) { GlassShape(cornerRadius) }
    val material = GlassTopAppBarDefaults.buttonMaterial()
    val stroke = GlassTopAppBarDefaults.buttonStroke()
    val baseColor = MiuixTheme.colorScheme.surfaceContainer
    val glassModifier = translatedModifier
        .glassShadow(
            shape = shape,
            shadow = GlassShadows.Regular,
            alpha = glassProgress,
        )
        .glass(
            backdrop = backdrop,
            shape = shape,
            material = material,
            alpha = glassProgress,
            stroke = stroke,
            enabled = glassProgress > 0.005f,
            shading = false,
        )
    val colors = CardDefaults.defaultColors(
        color = baseColor.copy(alpha = (1f - glassProgress).coerceIn(0f, 1f)),
    )

    if (onClick != null) {
        Card(
            modifier = glassModifier,
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            colors = colors,
            pressFeedbackType = pressFeedbackType,
            showIndication = showIndication,
            onClick = onClick,
            content = content,
        )
    } else {
        Card(
            modifier = glassModifier,
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            colors = colors,
            content = content,
        )
    }
}

@Composable
internal fun AppTopBar(
    title: String,
    scrollBehavior: ScrollBehavior,
    background: Color,
    backdrop: Backdrop? = null,
    isContentScrolled: Boolean? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    bottomContent: @Composable () -> Unit = {},
) {
    val effectiveBackdrop = if (LocalTopBarBlurEnabled.current) backdrop else null
    val useRail = LocalUseNavigationRail.current
    val railStartInset = LocalRailStartInset.current()
    val centerObstructionStart = LocalRailCenterObstructionStart.current()
    val expandable = !useRail
    val railPaddingModifier = if (useRail && railStartInset > 0.dp) {
        Modifier.padding(start = railStartInset)
    } else {
        Modifier
    }

    if (effectiveBackdrop != null && isContentScrolled != null) {
        GlassTopAppBar(
            title = title,
            isContentScrolled = isContentScrolled,
            contentModifier = railPaddingModifier,
            expandable = expandable,
            largeTitle = title,
            backdrop = effectiveBackdrop,
            progressiveBlur = true,
            bandBrush = GlassTopAppBarDefaults.bandBrush(background),
            scrollBehavior = scrollBehavior,
            centerObstructionStart = centerObstructionStart,
            navigationIcon = navigationIcon ?: {},
            actions = actions ?: {},
            bottomContent = bottomContent,
        )
    } else if (effectiveBackdrop != null) {
        GlassTopAppBar(
            title = title,
            contentModifier = railPaddingModifier,
            expandable = expandable,
            largeTitle = title,
            backdrop = effectiveBackdrop,
            progressiveBlur = true,
            bandBrush = GlassTopAppBarDefaults.bandBrush(background),
            scrollBehavior = scrollBehavior,
            centerObstructionStart = centerObstructionStart,
            navigationIcon = navigationIcon ?: {},
            actions = actions ?: {},
            bottomContent = bottomContent,
        )
    } else if (navigationIcon != null) {
        TopAppBar(
            title = title,
            modifier = railPaddingModifier,
            expandable = expandable,
            largeTitle = title,
            color = background,
            titleColor = MiuixTheme.colorScheme.onBackground,
            largeTitleColor = MiuixTheme.colorScheme.onBackground,
            scrollBehavior = scrollBehavior,
            centerObstructionStart = centerObstructionStart,
            navigationIcon = navigationIcon,
            actions = actions ?: {},
            bottomContent = bottomContent,
        )
    } else {
        TopAppBar(
            title = title,
            modifier = railPaddingModifier,
            expandable = expandable,
            largeTitle = title,
            color = background,
            titleColor = MiuixTheme.colorScheme.onBackground,
            largeTitleColor = MiuixTheme.colorScheme.onBackground,
            scrollBehavior = scrollBehavior,
            centerObstructionStart = centerObstructionStart,
            actions = actions ?: {},
            bottomContent = bottomContent,
        )
    }
}

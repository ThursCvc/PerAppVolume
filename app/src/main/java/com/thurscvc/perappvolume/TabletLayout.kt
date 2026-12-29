package com.thurscvc.perappvolume

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val TABLET_WIDTH_DP = 600
internal const val TWO_COLUMN_WIDTH_DP = 680

internal val LocalIsLargeScreen = compositionLocalOf { false }
internal val LocalUseNavigationRail = compositionLocalOf { false }
internal val LocalRailStartInset = compositionLocalOf<() -> Dp> { { 0.dp } }
internal val LocalRailCenterObstructionStart = compositionLocalOf<() -> Dp> { { Dp.Unspecified } }

@Composable
internal fun rememberIsLargeScreen(): Boolean =
    LocalConfiguration.current.screenWidthDp >= TABLET_WIDTH_DP

@Composable
internal fun CenteredMaxWidth(
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = maxWidth),
            content = content,
        )
    }
}

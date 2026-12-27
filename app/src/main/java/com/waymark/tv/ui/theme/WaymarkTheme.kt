package com.waymark.tv.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme as ComposeMaterialTheme
import androidx.compose.material3.darkColorScheme as composeDarkColorScheme
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/**
 * Alpine Ice — Gallery Dark design tokens calibrated for 960x540dp Android TV displays.
 */
object WaymarkColors {
    val Background = Color(0xFF0A0C10)
    val GlassPanel = Color(0xD9121419)
    val Surface = Color(0xFF14171F)
    val SurfaceGlass = Color(0x10FFFFFF)
    val SurfaceElevated = Color(0x24FFFFFF)
    val BorderSubtle = Color(0x18FFFFFF)
    val Accent = Color(0xFF7DD3FC)         // Alpine Ice
    val AccentText = Color(0xFF07131C)
    val AccentSoft = Color(0x297DD3FC)
    val Success = Color(0xFF6EE7B7)
    val SuccessSoft = Color(0x246EE7B7)
    val Warning = Color(0xFFFBBF24)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0x99F5F5F7)
    val TextMuted = Color(0x66F5F5F7)
    val Divider = Color(0x14FFFFFF)
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val WaymarkColorScheme = darkColorScheme(
    primary = WaymarkColors.Accent,
    onPrimary = WaymarkColors.AccentText,
    secondary = WaymarkColors.Accent,
    onSecondary = WaymarkColors.AccentText,
    background = WaymarkColors.Background,
    onBackground = WaymarkColors.TextPrimary,
    surface = WaymarkColors.Surface,
    onSurface = WaymarkColors.TextPrimary,
    surfaceVariant = WaymarkColors.SurfaceElevated,
    onSurfaceVariant = WaymarkColors.TextSecondary
)

private val ComposeWaymarkColorScheme = composeDarkColorScheme(
    primary = WaymarkColors.Accent,
    onPrimary = WaymarkColors.AccentText,
    secondary = WaymarkColors.Accent,
    onSecondary = WaymarkColors.AccentText,
    background = WaymarkColors.Background,
    onBackground = WaymarkColors.TextPrimary,
    surface = WaymarkColors.Surface,
    onSurface = WaymarkColors.TextPrimary,
    surfaceVariant = WaymarkColors.SurfaceElevated,
    onSurfaceVariant = WaymarkColors.TextSecondary
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun WaymarkTheme(content: @Composable () -> Unit) {
    ComposeMaterialTheme(colorScheme = ComposeWaymarkColorScheme) {
        MaterialTheme(
            colorScheme = WaymarkColorScheme,
            content = content
        )
    }
}

/**
 * Slim 38x22dp pill toggle matching the Alpine Ice HTML prototype — avoids the tall,
 * clunky Material3 Switch footprint on 960x540dp TV layouts.
 */
@Composable
fun WaymarkPillSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) WaymarkColors.Accent else Color(0x2EFFFFFF),
        animationSpec = tween(150),
        label = "SwitchTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 16.dp else 0.dp,
        animationSpec = tween(150),
        label = "SwitchThumb"
    )

    Box(
        modifier = modifier
            .size(width = 38.dp, height = 22.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

package com.desklink.app.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightScheme = lightColorScheme(
    primary = DlColors.Cobalt,
    onPrimary = Color.White,
    primaryContainer = DlColors.CobaltSoft,
    onPrimaryContainer = DlColors.CobaltPressed,
    secondary = DlColors.Ink,
    onSecondary = Color.White,
    background = DlColors.Canvas,
    onBackground = DlColors.Ink,
    surface = DlColors.Surface,
    onSurface = DlColors.Ink,
    surfaceVariant = DlColors.SurfaceSunken,
    onSurfaceVariant = DlColors.InkMuted,
    outline = DlColors.Hairline,
    outlineVariant = DlColors.Hairline,
    error = DlColors.Danger,
    onError = Color.White,
    errorContainer = DlColors.DangerSoft,
    onErrorContainer = DlColors.Danger,
    scrim = Color.Black
)

private val DarkScheme = darkColorScheme(
    primary = DlColors.NightCobalt,
    onPrimary = Color(0xFF001A3D),
    primaryContainer = Color(0xFF12355E),
    onPrimaryContainer = Color(0xFFD7E6FF),
    secondary = DlColors.NightInk,
    onSecondary = Color.Black,
    background = DlColors.Night,
    onBackground = DlColors.NightInk,
    surface = DlColors.NightSurface,
    onSurface = DlColors.NightInk,
    surfaceVariant = DlColors.NightSurfaceRaised,
    onSurfaceVariant = DlColors.NightMuted,
    outline = DlColors.NightHairlineStrong,
    outlineVariant = DlColors.NightHairline,
    error = DlColors.NightDanger,
    onError = Color(0xFF3B0000),
    errorContainer = Color(0xFF4A1714),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black
)

val DlShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun DeskLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightScheme,
        typography = DlTypography,
        shapes = DlShapes,
        content = content
    )
}

@Composable
fun DeskLinkSessionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = DlTypography,
        shapes = DlShapes,
        content = content
    )
}

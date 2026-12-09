package com.desklink.app.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * DeskLink's palette follows the Drizzle design language: an achromatic ladder
 * of ink and hairlines, with cobalt reserved for links and active states.
 */
object DlColors {
    val Canvas = Color(0xFFFAFAFA)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceSunken = Color(0xFFF4F4F5)
    val SurfaceHover = Color(0xFFF0F0F1)

    val Ink = Color(0xFF222222)
    val InkDark = Color(0xFF0A0A0A)
    val InkMuted = Color(0xFF444444)
    val InkTertiary = Color(0xFF71767B)
    val InkFaint = Color(0xFF9A9A9A)
    val Hairline = Color(0xFFE5E5E5)
    val HairlineStrong = Color(0xFFD2D2D2)

    val Cobalt = Color(0xFF006BE6)
    val CobaltPressed = Color(0xFF0059C2)
    val CobaltSoft = Color(0xFFEAF2FE)
    val CobaltHairline = Color(0xFFBBD6FA)

    val Success = Color(0xFF127A57)
    val SuccessSoft = Color(0xFFE9F6F0)
    val Danger = Color(0xFFB42318)
    val DangerSoft = Color(0xFFFFF3F2)
    val DangerHairline = Color(0xFFF0C7C2)
    val Amber = Color(0xFF9A6700)
    val AmberSoft = Color(0xFFFFF7E6)

    // Session chrome
    val Night = Color(0xFF050505)
    val NightChrome = Color(0xFF0E0E0E)
    val NightSurface = Color(0xFF161616)
    val NightSurfaceRaised = Color(0xFF1E1E1E)
    val NightHairline = Color(0x1FFFFFFF)
    val NightHairlineStrong = Color(0x38FFFFFF)
    val NightInk = Color(0xFFF6F6F6)
    val NightMuted = Color(0xFFA6A6A6)
    val NightFaint = Color(0xFF747474)
    val NightCobalt = Color(0xFF74ACFF)
    val NightDanger = Color(0xFFFF8A80)
}

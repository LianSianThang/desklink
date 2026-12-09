package com.desklink.app.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlRadius
import com.desklink.app.core.designsystem.theme.DlType

@Composable
fun DlPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    loadingText: String = "Working…",
    leadingIcon: ImageVector? = null,
    height: Dp = 48.dp
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = enabled && !loading
    val background by animateColorAsState(
        if (!active) DlColors.Hairline else if (pressed) DlColors.Ink else DlColors.InkDark,
        label = "primary-bg"
    )
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(background)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = active,
                onClick = onClick
            )
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(17.dp),
                color = Color.White,
                strokeWidth = 1.8.dp
            )
            Spacer(Modifier.width(10.dp))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = if (loading) loadingText else text,
            style = DlType.Label,
            color = if (active) Color.White else DlColors.InkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DlSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    height: Dp = 44.dp,
    dark: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val border = if (dark) DlColors.NightHairlineStrong else DlColors.Hairline
    val background = when {
        !enabled -> Color.Transparent
        pressed -> if (dark) DlColors.NightSurfaceRaised else DlColors.SurfaceHover
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(background)
            .border(BorderStroke(1.dp, border), RoundedCornerShape(DlRadius.lg))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (dark) DlColors.NightInk else DlColors.Ink,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = DlType.Label,
            color = when {
                !enabled -> DlColors.InkFaint
                dark -> DlColors.NightInk
                else -> DlColors.Ink
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DlLinkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Text(
        text = text,
        style = DlType.Label,
        color = if (enabled) DlColors.Cobalt else DlColors.InkFaint,
        modifier = modifier
            .clip(RoundedCornerShape(DlRadius.sm))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    )
}

@Composable
fun DlIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = DlColors.Ink,
    size: Dp = 40.dp,
    bordered: Boolean = false,
    background: Color = Color.Transparent
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(DlRadius.md))
            .background(if (pressed) DlColors.SurfaceHover else background)
            .then(
                if (bordered) Modifier.border(
                    1.dp,
                    DlColors.Hairline,
                    RoundedCornerShape(DlRadius.md)
                ) else Modifier
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(size * 0.5f)
        )
    }
}

@Composable
fun DlTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = DlColors.Cobalt,
    enabled: Boolean = true
) {
    Text(
        text = text,
        style = DlType.Label,
        color = if (enabled) color else color.copy(alpha = 0.4f),
        modifier = modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp)
    )
}

@Composable
fun DlButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

@Composable
fun DlChipButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    dark: Boolean = false
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 34.dp)
            .clip(RoundedCornerShape(DlRadius.md))
            .background(
                when {
                    selected && dark -> DlColors.NightInk
                    selected -> DlColors.InkDark
                    else -> Color.Transparent
                }
            )
            .border(
                1.dp,
                when {
                    selected && dark -> DlColors.NightInk
                    selected -> DlColors.InkDark
                    dark -> DlColors.NightHairlineStrong
                    else -> DlColors.Hairline
                },
                RoundedCornerShape(DlRadius.md)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = DlType.LabelSmall,
            color = when {
                selected && dark -> DlColors.Night
                selected -> Color.White
                !enabled -> if (dark) DlColors.NightFaint else DlColors.InkFaint
                dark -> DlColors.NightMuted
                else -> DlColors.InkMuted
            }
        )
    }
}

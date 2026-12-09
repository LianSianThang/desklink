package com.desklink.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlRadius
import com.desklink.app.core.designsystem.theme.DlType

@Composable
fun DlCard(
    modifier: Modifier = Modifier,
    background: Color = DlColors.Surface,
    borderColor: Color = DlColors.Hairline,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(DlRadius.xl))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(DlRadius.xl))
            .padding(padding),
        content = content
    )
}

@Composable
fun DlHairline(modifier: Modifier = Modifier, color: Color = DlColors.Hairline) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color)
    )
}

@Composable
fun DlSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = DlColors.InkFaint
) {
    Text(
        text = text.uppercase(),
        style = DlType.Micro,
        color = color,
        modifier = modifier
    )
}

@Composable
fun DlWordmark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    dark: Boolean = false,
    showText: Boolean = true
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.24f))
                .background(if (dark) DlColors.NightInk else DlColors.InkDark),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "d",
                color = if (dark) DlColors.Night else Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.62f).sp,
                lineHeight = (size.value * 0.7f).sp
            )
        }
        if (showText) {
            Spacer(Modifier.width(9.dp))
            Text(
                text = "DeskLink",
                style = DlType.Title.copy(letterSpacing = (-0.3).sp),
                color = if (dark) DlColors.NightInk else DlColors.Ink
            )
        }
    }
}

@Composable
fun DlAvatar(
    initials: String,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    dark: Boolean = false
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (dark) DlColors.NightSurfaceRaised else DlColors.SurfaceSunken)
            .border(1.dp, if (dark) DlColors.NightHairline else DlColors.Hairline, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials.take(2).uppercase(),
            style = DlType.LabelSmall,
            color = if (dark) DlColors.NightInk else DlColors.InkMuted
        )
    }
}

enum class DlTone { NEUTRAL, ONLINE, PENDING, DANGER, COBALT }

@Composable
fun DlStatusDot(tone: DlTone, modifier: Modifier = Modifier, size: Dp = 7.dp) {
    val color = when (tone) {
        DlTone.NEUTRAL -> DlColors.InkFaint
        DlTone.ONLINE -> DlColors.Success
        DlTone.PENDING -> DlColors.Amber
        DlTone.DANGER -> DlColors.Danger
        DlTone.COBALT -> DlColors.Cobalt
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun DlStatusBadge(
    text: String,
    tone: DlTone,
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    val dot = when (tone) {
        DlTone.NEUTRAL -> if (dark) DlColors.NightFaint else DlColors.InkFaint
        DlTone.ONLINE -> DlColors.Success
        DlTone.PENDING -> DlColors.Amber
        DlTone.DANGER -> DlColors.NightDanger
        DlTone.COBALT -> if (dark) DlColors.NightCobalt else DlColors.Cobalt
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(DlRadius.sm))
            .border(
                1.dp,
                if (dark) DlColors.NightHairline else DlColors.Hairline,
                RoundedCornerShape(DlRadius.sm)
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(dot)
        )
        Text(
            text = text,
            style = DlType.MonoSmall,
            color = if (dark) DlColors.NightMuted else DlColors.InkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DlKeyValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    valueColor: Color? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = DlType.BodySmall,
            color = if (dark) DlColors.NightMuted else DlColors.InkTertiary
        )
        Text(
            text = value,
            style = DlType.Mono,
            color = valueColor ?: if (dark) DlColors.NightInk else DlColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DlMetaRow(
    left: String,
    right: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(left, style = DlType.MonoSmall, color = if (dark) DlColors.NightFaint else DlColors.InkFaint)
        Text(right, style = DlType.MonoSmall, color = if (dark) DlColors.NightFaint else DlColors.InkFaint)
    }
}

@Composable
fun DlChip(
    text: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    dotTone: DlTone? = null
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(DlRadius.sm))
            .background(if (dark) DlColors.NightSurface else DlColors.SurfaceSunken)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dotTone != null) DlStatusDot(dotTone, size = 5.dp)
        Text(
            text = text,
            style = DlType.MonoSmall,
            color = if (dark) DlColors.NightMuted else DlColors.InkTertiary
        )
    }
}

@Composable
fun RowScope.DlSpacer() {
    Spacer(Modifier.weight(1f))
}

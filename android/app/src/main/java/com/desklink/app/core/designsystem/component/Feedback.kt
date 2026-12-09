package com.desklink.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlRadius
import com.desklink.app.core.designsystem.theme.DlType

@Composable
fun DlErrorBanner(
    message: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    onDismiss: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(if (dark) DlColors.NightSurface else DlColors.DangerSoft)
            .border(
                1.dp,
                if (dark) DlColors.NightHairline else DlColors.DangerHairline,
                RoundedCornerShape(DlRadius.lg)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = if (dark) DlColors.NightDanger else DlColors.Danger,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = message,
            style = DlType.BodySmall,
            color = if (dark) DlColors.NightInk else DlColors.Danger,
            modifier = Modifier.weight(1f)
        )
        if (onDismiss != null) {
            Text(
                text = "Dismiss",
                style = DlType.LabelSmall,
                color = if (dark) DlColors.NightMuted else DlColors.InkMuted,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(DlRadius.sm))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
fun DlNotice(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Info,
    dark: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(if (dark) DlColors.NightSurface else DlColors.SurfaceSunken)
            .border(
                1.dp,
                if (dark) DlColors.NightHairline else DlColors.Hairline,
                RoundedCornerShape(DlRadius.lg)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (dark) DlColors.NightMuted else DlColors.InkFaint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = DlType.BodySmall,
            color = if (dark) DlColors.NightMuted else DlColors.InkMuted,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun DlEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(DlRadius.xl))
                .background(DlColors.SurfaceSunken)
                .border(1.dp, DlColors.Hairline, RoundedCornerShape(DlRadius.xl)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = DlColors.InkTertiary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(text = title, style = DlType.Title, color = DlColors.Ink)
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = DlType.Body,
            color = DlColors.InkTertiary,
            modifier = Modifier.padding(horizontal = 24.dp),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

@Composable
fun DlLoadingBlock(
    label: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = if (dark) DlColors.NightMuted else DlColors.InkTertiary,
            strokeWidth = 1.8.dp
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = DlType.Body,
            color = if (dark) DlColors.NightMuted else DlColors.InkTertiary
        )
    }
}

@Composable
fun DlToast(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(DlColors.NightSurface)
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(DlRadius.lg))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DlStatusDot(DlTone.COBALT, size = 6.dp)
        Spacer(Modifier.width(9.dp))
        Text(
            text = message,
            style = DlType.BodySmall,
            color = DlColors.NightInk,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

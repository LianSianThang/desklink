package com.desklink.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlRadius
import com.desklink.app.core.designsystem.theme.DlType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DlSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    subtitle: String? = null,
    dark: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!visible) return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        sheetMaxWidth = 620.dp,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = if (dark) DlColors.NightSurface else DlColors.Surface,
        contentColor = if (dark) DlColors.NightInk else DlColors.Ink,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = if (dark) 0.72f else 0.30f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 2.dp)
                    .width(34.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (dark) DlColors.NightHairlineStrong else DlColors.HairlineStrong)
            )
        }
    ) {
        if (dark) DialogImmersiveEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 22.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = DlType.Heading,
                        color = if (dark) DlColors.NightInk else DlColors.Ink
                    )
                    if (subtitle != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = subtitle,
                            style = DlType.Body,
                            color = if (dark) DlColors.NightMuted else DlColors.InkTertiary
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(DlRadius.md))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close",
                        tint = if (dark) DlColors.NightMuted else DlColors.InkFaint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            content()
        }
    }
}

@Composable
fun DlSheetGroupLabel(text: String, dark: Boolean = false, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = DlType.Micro,
        color = if (dark) DlColors.NightFaint else DlColors.InkFaint,
        modifier = modifier.padding(top = 12.dp, bottom = 6.dp)
    )
}

@Composable
fun DlSheetDivider(dark: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(if (dark) DlColors.NightHairline else DlColors.Hairline)
    )
}

@Composable
fun DlSheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    val titleColor = when {
        danger -> if (dark) DlColors.NightDanger else DlColors.Danger
        dark -> DlColors.NightInk
        else -> DlColors.Ink
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DlRadius.md))
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(DlRadius.md))
                .background(if (dark) DlColors.NightSurfaceRaised else DlColors.SurfaceSunken)
                .border(
                    1.dp,
                    if (dark) DlColors.NightHairline else DlColors.Hairline,
                    RoundedCornerShape(DlRadius.md)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    danger -> if (dark) DlColors.NightDanger else DlColors.Danger
                    dark -> DlColors.NightMuted
                    else -> DlColors.InkMuted
                },
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = DlType.Label,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = DlType.BodySmall,
                    color = if (dark) DlColors.NightFaint else DlColors.InkTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun DlToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    dark: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DlRadius.md))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(DlRadius.md))
                .background(if (dark) DlColors.NightSurfaceRaised else DlColors.SurfaceSunken)
                .border(
                    1.dp,
                    if (dark) DlColors.NightHairline else DlColors.Hairline,
                    RoundedCornerShape(DlRadius.md)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (dark) DlColors.NightMuted else DlColors.InkMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = DlType.Label,
                color = if (dark) DlColors.NightInk else DlColors.Ink
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = DlType.BodySmall,
                    color = if (dark) DlColors.NightFaint else DlColors.InkTertiary
                )
            }
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = if (dark) DlColors.Night else Color.White,
                checkedTrackColor = if (dark) DlColors.NightCobalt else DlColors.InkDark,
                uncheckedThumbColor = if (dark) DlColors.NightMuted else DlColors.InkTertiary,
                uncheckedTrackColor = Color.Transparent,
                uncheckedBorderColor = if (dark) DlColors.NightHairlineStrong else DlColors.HairlineStrong
            )
        )
    }
}

@Composable
fun DlConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dark: Boolean = false,
    destructive: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (dark) DlColors.NightSurface else DlColors.Surface,
        titleContentColor = if (dark) DlColors.NightInk else DlColors.Ink,
        textContentColor = if (dark) DlColors.NightMuted else DlColors.InkMuted,
        shape = RoundedCornerShape(DlRadius.xl),
        title = { Text(title, style = DlType.Title) },
        text = {
            if (dark) DialogImmersiveEffect()
            Text(body, style = DlType.Body)
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    style = DlType.Label,
                    color = if (destructive) {
                        if (dark) DlColors.NightDanger else DlColors.Danger
                    } else if (dark) DlColors.NightCobalt else DlColors.Cobalt
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Cancel",
                    style = DlType.Label,
                    color = if (dark) DlColors.NightMuted else DlColors.InkTertiary
                )
            }
        }
    )
}

@Composable
private fun DialogImmersiveEffect() {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        val controller = WindowInsetsControllerCompat(window, view)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

@Composable
fun DlSheetEmpty(text: String, dark: Boolean = false) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            style = DlType.Body,
            color = if (dark) DlColors.NightFaint else DlColors.InkTertiary
        )
    }
}

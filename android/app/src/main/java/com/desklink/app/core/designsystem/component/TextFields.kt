package com.desklink.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlRadius
import com.desklink.app.core.designsystem.theme.DlType

@Composable
fun DlTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    hint: String? = null,
    placeholder: String = "",
    error: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minHeight: Dp = 46.dp,
    leadingIcon: ImageVector? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    dark: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null || hint != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label.orEmpty(),
                    style = DlType.LabelSmall,
                    color = if (dark) DlColors.NightMuted else DlColors.InkMuted
                )
                if (hint != null) {
                    Text(
                        text = hint,
                        style = DlType.MonoSmall,
                        color = if (dark) DlColors.NightFaint else DlColors.InkFaint
                    )
                }
            }
        }
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val borderColor = when {
            error != null -> if (dark) DlColors.NightDanger else DlColors.Danger
            focused -> if (dark) DlColors.NightInk else DlColors.Ink
            else -> if (dark) DlColors.NightHairlineStrong else DlColors.Hairline
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DlRadius.lg))
                .background(
                    when {
                        !enabled -> if (dark) DlColors.NightSurface else DlColors.SurfaceSunken
                        dark -> DlColors.NightSurfaceRaised
                        else -> DlColors.Surface
                    }
                )
                .border(1.dp, borderColor, RoundedCornerShape(DlRadius.lg))
                .heightIn(min = minHeight)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (dark) DlColors.NightFaint else DlColors.InkFaint,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(9.dp))
            }
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = DlType.BodyLarge,
                        color = if (dark) DlColors.NightFaint else DlColors.InkFaint
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    enabled = enabled,
                    textStyle = DlType.BodyLarge.copy(
                        color = when {
                            !enabled -> if (dark) DlColors.NightFaint else DlColors.InkTertiary
                            dark -> DlColors.NightInk
                            else -> DlColors.Ink
                        }
                    ),
                    singleLine = singleLine,
                    cursorBrush = SolidColor(if (dark) DlColors.NightInk else DlColors.Ink),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = keyboardType,
                        imeAction = imeAction
                    ),
                    keyboardActions = keyboardActions,
                    visualTransformation = visualTransformation,
                    interactionSource = interaction
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        if (error != null) {
            Text(
                text = error,
                style = DlType.MonoSmall,
                color = if (dark) DlColors.NightDanger else DlColors.Danger,
                modifier = Modifier.padding(top = 6.dp, start = 2.dp)
            )
        }
    }
}

@Composable
fun DlPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String = "Password",
    modifier: Modifier = Modifier,
    error: String? = null,
    enabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    dark: Boolean = false
) {
    var visible by remember { mutableStateOf(false) }
    DlTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        placeholder = "Enter your password",
        error = error,
        enabled = enabled,
        keyboardType = KeyboardType.Password,
        imeAction = imeAction,
        keyboardActions = keyboardActions,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        dark = dark,
        trailing = {
            Icon(
                imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = if (visible) "Hide password" else "Show password",
                tint = if (dark) DlColors.NightFaint else DlColors.InkFaint,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(DlRadius.sm))
                    .clickable(onClick = { visible = !visible })
                    .padding(8.dp)
            )
        }
    )
}

@Composable
fun DlSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(if (dark) DlColors.NightSurface else DlColors.SurfaceSunken)
            .border(
                1.dp,
                when {
                    focused && dark -> DlColors.NightHairlineStrong
                    focused -> DlColors.Ink
                    dark -> DlColors.NightHairline
                    else -> DlColors.Hairline
                },
                RoundedCornerShape(DlRadius.lg)
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "⌕",
            style = DlType.BodyLarge,
            color = if (dark) DlColors.NightFaint else DlColors.InkFaint
        )
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = DlType.Body,
                    color = if (dark) DlColors.NightFaint else DlColors.InkFaint
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                textStyle = DlType.Body.copy(
                    color = if (dark) DlColors.NightInk else DlColors.Ink
                ),
                singleLine = true,
                cursorBrush = SolidColor(if (dark) DlColors.NightInk else DlColors.Ink),
                interactionSource = interaction
            )
        }
        if (value.isNotEmpty()) {
            Text(
                text = "Clear",
                style = DlType.LabelSmall,
                color = if (dark) DlColors.NightMuted else DlColors.InkTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(DlRadius.sm))
                    .clickable { onValueChange("") }
                    .padding(4.dp)
            )
        }
    }
}

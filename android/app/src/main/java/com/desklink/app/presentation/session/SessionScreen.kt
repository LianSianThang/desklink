package com.desklink.app.presentation.session

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.desklink.app.AppContainer
import com.desklink.app.core.designsystem.component.DlChipButton
import com.desklink.app.core.designsystem.component.DlConfirmDialog
import com.desklink.app.core.designsystem.component.DlHairline
import com.desklink.app.core.designsystem.component.DlKeyValue
import com.desklink.app.core.designsystem.component.DlSearchField
import com.desklink.app.core.designsystem.component.DlSecondaryButton
import com.desklink.app.core.designsystem.component.DlSheet
import com.desklink.app.core.designsystem.component.DlSheetActionRow
import com.desklink.app.core.designsystem.component.DlSheetDivider
import com.desklink.app.core.designsystem.component.DlSheetEmpty
import com.desklink.app.core.designsystem.component.DlSheetGroupLabel
import com.desklink.app.core.designsystem.component.DlStatusBadge
import com.desklink.app.core.designsystem.component.DlStatusDot
import com.desklink.app.core.designsystem.component.DlTextField
import com.desklink.app.core.designsystem.component.DlTone
import com.desklink.app.core.designsystem.theme.DeskLinkSessionTheme
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlRadius
import com.desklink.app.core.designsystem.theme.DlType
import com.desklink.app.domain.model.DisplayInfo
import com.desklink.app.domain.model.ModifierKey
import com.desklink.app.domain.model.QualityPreset
import com.desklink.app.domain.model.RemoteApp
import com.desklink.app.domain.model.RemoteKeys
import com.desklink.app.domain.model.SystemAction
import com.desklink.app.domain.model.VirtualKeys
import com.desklink.app.presentation.AppViewModel
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

private enum class SessionSheet { KEYBOARD, APPS, QUALITY, POWER, HELP }

@Composable
fun SessionScreen(
    container: AppContainer,
    appViewModel: AppViewModel,
    onClosed: (String?) -> Unit
) {
    val viewModel: SessionViewModel = viewModel(factory = SessionViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var sheet by remember { mutableStateOf<SessionSheet?>(null) }
    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    val haptics = LocalHapticFeedback.current

    fun clampPan(value: Offset, zoomValue: Float): Offset {
        if (state.frameWidth <= 0 || state.frameHeight <= 0 ||
            viewport.width <= 0 || viewport.height <= 0
        ) {
            return Offset.Zero
        }
        val fit = min(
            viewport.width.toFloat() / state.frameWidth,
            viewport.height.toFloat() / state.frameHeight
        )
        val drawWidth = state.frameWidth * fit * zoomValue
        val drawHeight = state.frameHeight * fit * zoomValue
        val maxX = ((drawWidth - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((drawHeight - viewport.height) / 2f).coerceAtLeast(0f)
        return Offset(
            value.x.coerceIn(-maxX, maxX),
            value.y.coerceIn(-maxY, maxY)
        )
    }

    fun resetView() {
        zoom = 1f
        pan = Offset.Zero
    }

    fun openSheet(target: SessionSheet) {
        chromeVisible = true
        sheet = target
    }

    LaunchedEffect(zoom, viewport, state.frameWidth, state.frameHeight) {
        pan = clampPan(pan, zoom)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SessionEvent.Toast -> appViewModel.showToast(event.message)
                is SessionEvent.Exit -> onClosed(event.message)
                is SessionEvent.AuthExpired -> appViewModel.onAuthFailure(event.message)
                SessionEvent.AppsSheetClose -> sheet = null
            }
        }
    }

    LaunchedEffect(state.phase, chromeVisible, sheet) {
        if (state.phase == SessionPhase.ACTIVE && chromeVisible && sheet == null) {
            kotlinx.coroutines.delay(9_000)
            chromeVisible = false
        }
    }

    BackHandler {
        when {
            state.phase == SessionPhase.ENDED -> viewModel.exitToDevices()
            confirmDisconnect -> confirmDisconnect = false
            sheet != null -> sheet = null
            !chromeVisible -> chromeVisible = true
            else -> confirmDisconnect = true
        }
    }

    SessionImmersiveEffect()

    DeskLinkSessionTheme {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(DlColors.Night)
        ) {
            val wide = maxWidth >= 700.dp
            val live = state.phase == SessionPhase.ACTIVE

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewport = it }
                    .sessionGestures(
                        enabled = live,
                        frameWidth = state.frameWidth,
                        frameHeight = state.frameHeight,
                        viewport = viewport,
                        zoomProvider = { zoom },
                        panProvider = { pan },
                        onTap = { x, y -> viewModel.tap(x, y) },
                        onRightClick = { x, y -> viewModel.tap(x, y, "right") },
                        onMove = viewModel::mouseMove,
                        onHoldStart = { x, y -> viewModel.mouseDown(x, y) },
                        onHoldEnd = { x, y -> viewModel.mouseUp(x, y) },
                        onScroll = { x, y, delta, horizontal ->
                            viewModel.scroll(x, y, delta, horizontal)
                        },
                        onZoom = { factor, focal ->
                            val previous = zoom
                            val next = (zoom * factor).coerceIn(1f, 4f)
                            if (next != previous) {
                                val center = Offset(viewport.width / 2f, viewport.height / 2f)
                                val ratio = next / previous
                                val adjusted = pan * ratio + (focal - center) * (1f - ratio)
                                pan = clampPan(adjusted, next)
                                zoom = next
                                if (next <= 1.001f) pan = Offset.Zero
                            }
                        },
                        onPan = { delta -> pan = clampPan(pan + delta, zoom) },
                        onLongPressFeedback = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onInteraction = {
                            if (chromeVisible && sheet == null) chromeVisible = false
                        }
                    )
            ) {
                val image = state.frame ?: return@Canvas
                if (image.width <= 0 || image.height <= 0) return@Canvas
                val fit = min(
                    size.width / image.width,
                    size.height / image.height
                )
                val drawWidth = image.width * fit * zoom
                val drawHeight = image.height * fit * zoom
                val left = (size.width - drawWidth) / 2f + pan.x
                val top = (size.height - drawHeight) / 2f + pan.y

                drawImage(
                    image = image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                    dstSize = IntSize(
                        drawWidth.roundToInt().coerceAtLeast(1),
                        drawHeight.roundToInt().coerceAtLeast(1)
                    ),
                    filterQuality = FilterQuality.Medium
                )

                val cursor = state.cursor
                if (cursor != null) {
                    val cx = left + cursor.x * drawWidth
                    val cy = top + cursor.y * drawHeight
                    val center = Offset(cx, cy)
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.45f),
                        radius = 9.dp.toPx(),
                        center = Offset(cx + 1.5f, cy + 1.5f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 5.5.dp.toPx(),
                        center = center
                    )
                    drawCircle(
                        color = DlColors.Cobalt,
                        radius = 5.5.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }
            }

            AnimatedVisibility(
                visible = state.phase == SessionPhase.RECONNECTING,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 74.dp),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(DlColors.NightSurface)
                        .border(1.dp, DlColors.NightHairline, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        color = DlColors.NightCobalt,
                        strokeWidth = 1.6.dp
                    )
                    Text(
                        text = "Reconnecting…",
                        style = DlType.BodySmall,
                        color = DlColors.NightInk
                    )
                }
            }

            if (state.phase == SessionPhase.CONNECTING) {
                SessionStatusOverlay(
                    icon = Icons.Outlined.DesktopWindows,
                    title = "Connecting to ${state.deviceName}",
                    body = state.detailLine,
                    showSpinner = true
                )
            }

            if (state.phase == SessionPhase.PENDING) {
                PendingOverlay(
                    state = state,
                    clientName = container.preferences.clientName,
                    onCancel = { viewModel.requestExit() }
                )
            }

            if (state.phase == SessionPhase.RECONNECTING && state.frame == null) {
                SessionStatusOverlay(
                    icon = Icons.Outlined.WifiOff,
                    title = "Reconnecting",
                    body = "The relay connection dropped. DeskLink keeps trying in the background.",
                    showSpinner = true
                )
            }

            AnimatedVisibility(
                visible = chromeVisible,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically { -it / 2 } + fadeIn(),
                exit = slideOutVertically { -it / 2 } + fadeOut()
            ) {
                SessionTopChrome(
                    state = state,
                    wide = wide,
                    onDisconnect = {
                        if (state.phase == SessionPhase.ENDED) {
                            viewModel.exitToDevices()
                        } else {
                            confirmDisconnect = true
                        }
                    },
                    onHelp = { openSheet(SessionSheet.HELP) },
                    onHide = { chromeVisible = false }
                )
            }

            AnimatedVisibility(
                visible = chromeVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (zoom > 1.005f) {
                        Row(
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(DlColors.NightSurface)
                                .border(1.dp, DlColors.NightHairline, RoundedCornerShape(50))
                                .clickable { resetView() }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ZoomOutMap,
                                contentDescription = null,
                                tint = DlColors.NightMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${(zoom * 100).roundToInt()}% · fit",
                                style = DlType.MonoSmall,
                                color = DlColors.NightMuted
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(DlRadius.xxl))
                            .background(DlColors.NightChrome.copy(alpha = 0.96f))
                            .border(1.dp, DlColors.NightHairline, RoundedCornerShape(DlRadius.xxl))
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        DockAction(Icons.Outlined.Apps, "Apps") {
                            openSheet(SessionSheet.APPS)
                        }
                        DockAction(Icons.Outlined.Keyboard, "Keys") {
                            openSheet(SessionSheet.KEYBOARD)
                        }
                        DockAction(Icons.Outlined.Tune, "Quality") {
                            openSheet(SessionSheet.QUALITY)
                        }
                        DockAction(Icons.Outlined.PowerSettingsNew, "Power") {
                            openSheet(SessionSheet.POWER)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !chromeVisible,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 10.dp),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(DlColors.NightSurface.copy(alpha = 0.92f))
                        .border(1.dp, DlColors.NightHairline, RoundedCornerShape(50))
                        .clickable { chromeVisible = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DlStatusDot(
                        tone = if (live) DlTone.ONLINE else DlTone.PENDING,
                        size = 5.dp
                    )
                    Text(
                        text = "Controls",
                        style = DlType.MonoSmall,
                        color = DlColors.NightMuted
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = DlColors.NightFaint,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (state.phase == SessionPhase.ENDED) {
                EndedOverlay(
                    title = state.endedTitle ?: "Session ended",
                    body = state.endedBody ?: "The remote session has ended.",
                    onClose = { viewModel.exitToDevices() }
                )
            }
        }

        val closeSheet = { sheet = null }

        when (sheet) {
            SessionSheet.KEYBOARD -> KeyboardSheet(
                state = state,
                viewModel = viewModel,
                onDismiss = closeSheet
            )

            SessionSheet.APPS -> AppsSheet(
                state = state,
                viewModel = viewModel,
                onDismiss = closeSheet
            )

            SessionSheet.QUALITY -> QualitySheet(
                state = state,
                viewModel = viewModel,
                zoom = zoom,
                onResetView = ::resetView,
                onDismiss = closeSheet
            )

            SessionSheet.POWER -> PowerSheet(
                viewModel = viewModel,
                onDismiss = closeSheet
            )

            SessionSheet.HELP -> HelpSheet(
                state = state,
                container = container,
                zoom = zoom,
                onResetView = ::resetView,
                viewModel = viewModel,
                onDismiss = closeSheet
            )

            null -> Unit
        }

        if (confirmDisconnect) {
            val isPending = state.phase == SessionPhase.PENDING
            DlConfirmDialog(
                title = if (isPending) "Cancel request?" else "Disconnect?",
                body = if (isPending) {
                    "The PC will stop waiting for approval and this session will close."
                } else {
                    "The stream stops immediately. You can reconnect from your devices at any time."
                },
                confirmLabel = if (isPending) "Cancel request" else "Disconnect",
                onConfirm = {
                    confirmDisconnect = false
                    viewModel.disconnectNow()
                },
                onDismiss = { confirmDisconnect = false },
                dark = true,
                destructive = true
            )
        }
    }
}

/* ---------------------------------------------------------------------- */
/* Chrome                                                                  */
/* ---------------------------------------------------------------------- */

@Composable
private fun SessionTopChrome(
    state: SessionUiState,
    wide: Boolean,
    onDisconnect: () -> Unit,
    onHelp: () -> Unit,
    onHide: () -> Unit
) {
    val badge = when (state.phase) {
        SessionPhase.ACTIVE -> "LIVE" to DlTone.ONLINE
        SessionPhase.PENDING -> "APPROVAL" to DlTone.PENDING
        SessionPhase.RECONNECTING -> "RETRY" to DlTone.PENDING
        SessionPhase.CONNECTING -> "LINKING" to DlTone.COBALT
        SessionPhase.ENDED -> "ENDED" to DlTone.DANGER
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.88f),
                    0.72f to Color.Black.copy(alpha = 0.38f),
                    1f to Color.Transparent
                )
            )
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 1180.dp)
                .padding(horizontal = 10.dp)
                .padding(top = 8.dp, bottom = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChromeIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = "Disconnect",
                onClick = onDisconnect
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = state.deviceName,
                        style = DlType.TitleSmall,
                        color = DlColors.NightInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    DlStatusBadge(text = badge.first, tone = badge.second, dark = true)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(state.detailLine)
                        if (state.addressLabel.isNotBlank()) {
                            append(" · ")
                            append(state.addressLabel)
                        }
                    },
                    style = DlType.MonoSmall,
                    color = DlColors.NightMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (wide) {
                Spacer(Modifier.width(10.dp))
                StreamStatsPill(state)
            }

            Spacer(Modifier.width(8.dp))
            ChromeIconButton(
                icon = Icons.Outlined.HelpOutline,
                contentDescription = "Gestures and help",
                onClick = onHelp
            )
            Spacer(Modifier.width(4.dp))
            ChromeIconButton(
                icon = Icons.Outlined.VisibilityOff,
                contentDescription = "Hide controls",
                onClick = onHide
            )
        }
    }
}

@Composable
private fun ChromeIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(DlRadius.md))
            .background(DlColors.NightSurface.copy(alpha = 0.78f))
            .border(1.dp, DlColors.NightHairline, RoundedCornerShape(DlRadius.md))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = DlColors.NightInk,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun StreamStatsPill(state: SessionUiState) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(DlColors.NightSurface.copy(alpha = 0.78f))
            .border(1.dp, DlColors.NightHairline, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val width = if (state.stats.width > 0) state.stats.width else state.frameWidth
        val height = if (state.stats.height > 0) state.stats.height else state.frameHeight
        Text(
            text = if (width > 0) "$width×$height" else "—",
            style = DlType.MonoSmall,
            color = DlColors.NightMuted
        )
        Box(
            Modifier
                .width(1.dp)
                .height(11.dp)
                .background(DlColors.NightHairline)
        )
        Text(
            text = if (state.stats.fps > 0) {
                "${state.stats.fps.roundToInt()} fps"
            } else {
                "—"
            },
            style = DlType.MonoSmall,
            color = DlColors.NightMuted
        )
        Box(
            Modifier
                .width(1.dp)
                .height(11.dp)
                .background(DlColors.NightHairline)
        )
        Text(
            text = state.quality.label,
            style = DlType.MonoSmall,
            color = DlColors.NightMuted
        )
    }
}

@Composable
private fun DockAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(66.dp)
            .clip(RoundedCornerShape(DlRadius.xl))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = DlColors.NightMuted,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = DlType.MonoSmall,
            color = DlColors.NightMuted
        )
    }
}

/* ---------------------------------------------------------------------- */
/* Status overlays                                                         */
/* ---------------------------------------------------------------------- */

@Composable
private fun SessionStatusOverlay(
    icon: ImageVector,
    title: String,
    body: String,
    showSpinner: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f)),
        contentAlignment = Alignment.Center
    ) {
        SessionCard {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(DlRadius.xl))
                    .background(DlColors.NightSurfaceRaised)
                    .border(1.dp, DlColors.NightHairline, RoundedCornerShape(DlRadius.xl)),
                contentAlignment = Alignment.Center
            ) {
                if (showSpinner) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = DlColors.NightCobalt,
                        strokeWidth = 1.8.dp
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = DlColors.NightMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = DlType.Section,
                color = DlColors.NightInk,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                style = DlType.Body,
                color = DlColors.NightMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PendingOverlay(
    state: SessionUiState,
    clientName: String,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f)),
        contentAlignment = Alignment.Center
    ) {
        SessionCard {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(DlRadius.xl))
                    .background(DlColors.NightSurfaceRaised)
                    .border(1.dp, DlColors.NightHairline, RoundedCornerShape(DlRadius.xl)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = DlColors.NightCobalt,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Approve on the PC",
                style = DlType.Section,
                color = DlColors.NightInk,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${state.deviceName} is asking the person at the PC to allow " +
                    "“$clientName”. Streaming starts as soon as it is accepted.",
                style = DlType.Body,
                color = DlColors.NightMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            val remaining = state.pendingRemainingMs
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "REQUEST EXPIRES IN",
                    style = DlType.Micro,
                    color = DlColors.NightFaint
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatCountdown(remaining),
                    style = DlType.Mono,
                    color = if (remaining < 15_000) DlColors.NightDanger else DlColors.NightInk
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (remaining / 60_000f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(50)),
                color = DlColors.NightCobalt,
                trackColor = DlColors.NightSurfaceRaised
            )
            Spacer(Modifier.height(18.dp))
            DlSecondaryButton(
                text = "Cancel request",
                onClick = onCancel,
                dark = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun EndedOverlay(
    title: String,
    body: String,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        SessionCard {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(DlRadius.xl))
                    .background(DlColors.NightSurfaceRaised)
                    .border(1.dp, DlColors.NightHairline, RoundedCornerShape(DlRadius.xl)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = DlColors.NightMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = DlType.Section,
                color = DlColors.NightInk,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                style = DlType.Body,
                color = DlColors.NightMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            NightPrimaryButton(
                text = "Back to devices",
                onClick = onClose,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SessionCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 400.dp)
            .clip(RoundedCornerShape(DlRadius.xxl))
            .background(DlColors.NightSurface)
            .border(1.dp, DlColors.NightHairlineStrong, RoundedCornerShape(DlRadius.xxl))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

/* ---------------------------------------------------------------------- */
/* Sheets                                                                  */
/* ---------------------------------------------------------------------- */

@Composable
private fun KeyboardSheet(
    state: SessionUiState,
    viewModel: SessionViewModel,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var enterAfter by remember { mutableStateOf(false) }

    DlSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Keyboard",
        subtitle = "Type into the PC or send special keys",
        dark = true
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
        ) {
            DlTextField(
                value = text,
                onValueChange = { text = it.take(4000) },
                label = "Text to the PC",
                placeholder = "Message, search terms, passwords…",
                singleLine = false,
                minHeight = 88.dp,
                dark = true
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NightPrimaryButton(
                    text = "Send text",
                    onClick = {
                        if (text.isNotEmpty()) {
                            viewModel.sendText(text)
                            if (enterAfter) viewModel.pressKey(VirtualKeys.ENTER)
                            text = ""
                        }
                    },
                    enabled = state.phase == SessionPhase.ACTIVE && text.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                )
                DlSecondaryButton(
                    text = "Backspace",
                    onClick = { viewModel.backspace() },
                    dark = true
                )
            }
            Spacer(Modifier.height(8.dp))
            DlChipButton(
                text = "Press Enter after sending",
                onClick = { enterAfter = !enterAfter },
                selected = enterAfter,
                dark = true
            )

            DlSheetGroupLabel("Modifiers", dark = true)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RemoteKeys.modifiers.forEach { key ->
                    DlChipButton(
                        text = key.label,
                        onClick = { viewModel.toggleModifier(key.vk) },
                        selected = state.activeModifiers.contains(key.vk),
                        dark = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (state.activeModifiers.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Modifiers stay active for the next key.",
                        style = DlType.MonoSmall,
                        color = DlColors.NightFaint,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Clear",
                        style = DlType.LabelSmall,
                        color = DlColors.NightCobalt,
                        modifier = Modifier
                            .clip(RoundedCornerShape(DlRadius.sm))
                            .clickable { viewModel.clearModifiers() }
                            .padding(4.dp)
                    )
                }
            }

            KeySection("Navigation", RemoteKeys.navigation, viewModel)
            KeySection("Arrow keys", RemoteKeys.arrows, viewModel)
            KeySection("Editing", RemoteKeys.editing, viewModel)

            Spacer(Modifier.height(4.dp))
            DlSecondaryButton(
                text = "Release all keys and mouse buttons",
                onClick = { viewModel.releaseAllKeys() },
                dark = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun KeySection(
    label: String,
    keys: List<ModifierKey>,
    viewModel: SessionViewModel
) {
    DlSheetGroupLabel(label, dark = true)
    keys.chunked(4).forEach { row ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            row.forEach { key ->
                DlChipButton(
                    text = key.label,
                    onClick = { viewModel.pressKey(key.vk) },
                    dark = true,
                    modifier = Modifier.weight(1f)
                )
            }
            repeat(4 - row.size) {
                Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun AppsSheet(
    state: SessionUiState,
    viewModel: SessionViewModel,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (state.apps.isEmpty()) viewModel.loadApps()
    }

    DlSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Apps",
        subtitle = "Launch something on ${state.deviceName}",
        dark = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DlSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search apps",
                dark = true,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(DlRadius.lg))
                    .background(DlColors.NightSurface)
                    .border(1.dp, DlColors.NightHairline, RoundedCornerShape(DlRadius.lg))
                    .clickable { viewModel.loadApps() },
                contentAlignment = Alignment.Center
            ) {
                if (state.appsLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = DlColors.NightMuted,
                        strokeWidth = 1.6.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh app list",
                        tint = DlColors.NightMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        val filtered = remember(state.apps, query) {
            val needle = query.trim()
            if (needle.isEmpty()) {
                state.apps
            } else {
                state.apps.filter {
                    it.name.contains(needle, ignoreCase = true) ||
                        it.category.contains(needle, ignoreCase = true)
                }
            }
        }

        when {
            state.appsLoading && state.apps.isEmpty() -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = DlColors.NightMuted,
                        strokeWidth = 1.6.dp
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = "Reading the app catalog…",
                        style = DlType.Body,
                        color = DlColors.NightMuted
                    )
                }
            }

            filtered.isEmpty() -> {
                DlSheetEmpty(
                    text = if (state.apps.isEmpty()) {
                        "The PC hasn't reported any apps yet. Refresh, or launch one at the PC."
                    } else {
                        "No apps match “$query”."
                    },
                    dark = true
                )
            }

            else -> {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    filtered
                        .groupBy { it.category.ifBlank { "Applications" } }
                        .entries
                        .sortedBy { it.key }
                        .forEach { (category, apps) ->
                            DlSheetGroupLabel(category, dark = true)
                            apps.forEach { app ->
                                AppRow(
                                    app = app,
                                    launching = state.launchingAppId == app.id,
                                    onClick = { viewModel.launchApp(app) }
                                )
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: RemoteApp,
    launching: Boolean,
    onClick: () -> Unit
) {
    DlSheetActionRow(
        icon = Icons.Outlined.OpenInNew,
        title = app.name,
        subtitle = app.category,
        onClick = if (launching) null else onClick,
        dark = true,
        trailing = if (launching) {
            {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = DlColors.NightMuted,
                    strokeWidth = 1.6.dp
                )
            }
        } else {
            null
        }
    )
}

@Composable
private fun QualitySheet(
    state: SessionUiState,
    viewModel: SessionViewModel,
    zoom: Float,
    onResetView: () -> Unit,
    onDismiss: () -> Unit
) {
    DlSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Stream quality",
        subtitle = "Balance detail against bandwidth",
        dark = true
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
        ) {
            QualityPreset.entries.forEach { preset ->
                QualityRow(
                    preset = preset,
                    selected = state.quality == preset,
                    onClick = { viewModel.setQuality(preset) }
                )
            }

            val displays = state.displays
            if (displays.size > 1) {
                DlSheetGroupLabel("Monitor", dark = true)
                displays.forEach { display ->
                    MonitorRow(
                        display = display,
                        selected = state.monitorIndex == display.index,
                        onClick = { viewModel.setMonitor(display.index) }
                    )
                }
            }

            DlSheetGroupLabel("This stream", dark = true)
            DlKeyValue(
                label = "Resolution",
                value = if (state.stats.width > 0) {
                    "${state.stats.width} × ${state.stats.height}"
                } else {
                    "Waiting for frames"
                },
                dark = true
            )
            Spacer(Modifier.height(6.dp))
            DlKeyValue(
                label = "Frame rate",
                value = if (state.stats.fps > 0) {
                    "${state.stats.fps.roundToInt()} fps"
                } else {
                    "—"
                },
                dark = true
            )
            Spacer(Modifier.height(6.dp))
            DlKeyValue(
                label = "View",
                value = if (zoom > 1.005f) "${(zoom * 100).roundToInt()}% zoom" else "Fit",
                dark = true
            )

            if (zoom > 1.005f) {
                Spacer(Modifier.height(12.dp))
                DlSecondaryButton(
                    text = "Reset view",
                    onClick = onResetView,
                    dark = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun QualityRow(
    preset: QualityPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DlRadius.md))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SelectionRing(selected)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = preset.label,
                style = DlType.Label,
                color = DlColors.NightInk
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = preset.summary,
                style = DlType.BodySmall,
                color = DlColors.NightFaint
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = DlColors.NightCobalt,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MonitorRow(
    display: DisplayInfo,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DlRadius.md))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SelectionRing(selected)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = display.label,
                style = DlType.Label,
                color = DlColors.NightInk
            )
            Text(
                text = display.resolutionLabel + if (display.primary) " · primary" else "",
                style = DlType.MonoSmall,
                color = DlColors.NightFaint
            )
        }
    }
}

@Composable
private fun SelectionRing(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(CircleShape)
            .border(
                1.dp,
                if (selected) DlColors.NightCobalt else DlColors.NightHairlineStrong,
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(DlColors.NightCobalt)
            )
        }
    }
}

@Composable
private fun PowerSheet(
    viewModel: SessionViewModel,
    onDismiss: () -> Unit
) {
    var pending by remember { mutableStateOf<SystemAction?>(null) }
    val actions = listOf(
        SystemAction.LOCK to Icons.Outlined.Lock,
        SystemAction.SLEEP to Icons.Outlined.Bedtime,
        SystemAction.RESTART to Icons.Outlined.RestartAlt,
        SystemAction.SHUTDOWN to Icons.Outlined.PowerSettingsNew,
        SystemAction.LOGOFF to Icons.Outlined.Logout,
        SystemAction.CANCEL_SHUTDOWN to Icons.Outlined.Cancel
    )

    DlSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Power",
        subtitle = "Run a command on the remote PC",
        dark = true
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
        ) {
            actions.forEach { (action, icon) ->
                DlSheetActionRow(
                    icon = icon,
                    title = action.label,
                    subtitle = action.description,
                    onClick = { pending = action },
                    dark = true,
                    danger = action.isDestructive
                )
            }
            Spacer(Modifier.height(10.dp))
            DlHairline(color = DlColors.NightHairline)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Restart and shutdown wait 30 seconds. If you change your mind, run " +
                    "Cancel shutdown before the timer ends. Power commands can end this session.",
                style = DlType.BodySmall,
                color = DlColors.NightFaint
            )
        }
    }

    val action = pending
    if (action != null) {
        DlConfirmDialog(
            title = "${action.label} the PC?",
            body = when (action) {
                SystemAction.LOCK -> "Windows locks immediately. The session stays connected."
                SystemAction.SLEEP -> "The PC goes to sleep. The session ends and the PC can only be woken locally."
                SystemAction.RESTART -> "Restart in 30 seconds. Open apps will close and the session will end."
                SystemAction.SHUTDOWN -> "Shut down in 30 seconds. Open apps will close and the session will end."
                SystemAction.LOGOFF -> "Sign out of Windows now. Open apps will close and the session ends."
                SystemAction.CANCEL_SHUTDOWN -> "Cancel any pending shutdown or restart on the PC."
            },
            confirmLabel = when (action) {
                SystemAction.LOCK -> "Lock now"
                SystemAction.SLEEP -> "Sleep"
                SystemAction.RESTART -> "Restart"
                SystemAction.SHUTDOWN -> "Shut down"
                SystemAction.LOGOFF -> "Sign out"
                SystemAction.CANCEL_SHUTDOWN -> "Cancel shutdown"
            },
            onConfirm = {
                pending = null
                viewModel.performSystem(action)
                onDismiss()
            },
            onDismiss = { pending = null },
            dark = true,
            destructive = action.isDestructive
        )
    }
}

@Composable
private fun HelpSheet(
    state: SessionUiState,
    container: AppContainer,
    zoom: Float,
    onResetView: () -> Unit,
    viewModel: SessionViewModel,
    onDismiss: () -> Unit
) {
    DlSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Gestures & details",
        subtitle = "Touch maps to the PC's mouse and keyboard",
        dark = true
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 500.dp)
                .verticalScroll(rememberScrollState())
        ) {
            DlSheetGroupLabel("Touch", dark = true)
            GestureRow("Tap", "Left click at the touched point")
            GestureRow("Hold 0.5 s", "Press and drag; haptic feedback marks the grab")
            GestureRow("Two-finger tap", "Right click")
            GestureRow("Two-finger drag", "Scroll the PC window")
            GestureRow("Pinch", "Zoom the local view (up to 400%)")
            GestureRow("Drag while zoomed", "Pan the local view instead of the cursor")

            DlSheetGroupLabel("Session", dark = true)
            DlKeyValue("PC", state.deviceName, dark = true)
            Spacer(Modifier.height(5.dp))
            DlKeyValue("Address", state.addressLabel.ifBlank { "—" }, dark = true)
            Spacer(Modifier.height(5.dp))
            DlKeyValue("This device", container.preferences.clientName, dark = true)
            Spacer(Modifier.height(5.dp))
            DlKeyValue("Relay", container.preferences.serverUrl, dark = true)
            Spacer(Modifier.height(5.dp))
            DlKeyValue(
                "Session",
                state.grant.sessionId.take(12).ifBlank { "—" },
                dark = true
            )
            Spacer(Modifier.height(5.dp))
            DlKeyValue(
                "Quality",
                state.quality.label,
                dark = true
            )
            if (zoom > 1.005f) {
                Spacer(Modifier.height(10.dp))
                DlSecondaryButton(
                    text = "Reset view",
                    onClick = onResetView,
                    dark = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(10.dp))
            DlSecondaryButton(
                text = "Release all keys and mouse buttons",
                onClick = { viewModel.releaseAllKeys() },
                dark = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Everything travels through your relay and is scoped to this session. " +
                    "Closing this screen ends the session; the PC keeps running.",
                style = DlType.BodySmall,
                color = DlColors.NightFaint
            )
        }
    }
}

@Composable
private fun GestureRow(gesture: String, action: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = gesture,
            style = DlType.MonoSmall,
            color = DlColors.NightInk,
            modifier = Modifier.width(128.dp)
        )
        Text(
            text = action,
            style = DlType.BodySmall,
            color = DlColors.NightMuted,
            modifier = Modifier.weight(1f)
        )
    }
}

/* ---------------------------------------------------------------------- */
/* Shared session button                                                   */
/* ---------------------------------------------------------------------- */

@Composable
private fun NightPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(DlRadius.lg))
            .background(if (enabled && !loading) DlColors.NightInk else DlColors.NightSurfaceRaised)
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    color = DlColors.Night,
                    strokeWidth = 1.6.dp
                )
            }
            Text(
                text = text,
                style = DlType.Label,
                color = if (enabled && !loading) DlColors.Night else DlColors.NightFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/* ---------------------------------------------------------------------- */
/* Immersive chrome                                                        */
/* ---------------------------------------------------------------------- */

@Composable
private fun SessionImmersiveEffect() {
    val view = LocalView.current
    val context = LocalContext.current

    DisposableEffect(view) {
        val window = context.findActivity()?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, view) }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private fun formatCountdown(remainingMs: Long): String {
    val seconds = (remainingMs / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
}

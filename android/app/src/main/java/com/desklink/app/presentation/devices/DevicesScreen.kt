package com.desklink.app.presentation.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.desklink.app.AppContainer
import com.desklink.app.core.designsystem.component.DlAvatar
import com.desklink.app.core.designsystem.component.DlCard
import com.desklink.app.core.designsystem.component.DlChip
import com.desklink.app.core.designsystem.component.DlEmptyState
import com.desklink.app.core.designsystem.component.DlErrorBanner
import com.desklink.app.core.designsystem.component.DlHairline
import com.desklink.app.core.designsystem.component.DlIconButton
import com.desklink.app.core.designsystem.component.DlNotice
import com.desklink.app.core.designsystem.component.DlPrimaryButton
import com.desklink.app.core.designsystem.component.DlSecondaryButton
import com.desklink.app.core.designsystem.component.DlSectionLabel
import com.desklink.app.core.designsystem.component.DlSheet
import com.desklink.app.core.designsystem.component.DlSheetActionRow
import com.desklink.app.core.designsystem.component.DlSheetDivider
import com.desklink.app.core.designsystem.component.DlSheetGroupLabel
import com.desklink.app.core.designsystem.component.DlStatusBadge
import com.desklink.app.core.designsystem.component.DlTextField
import com.desklink.app.core.designsystem.component.DlTone
import com.desklink.app.core.designsystem.component.DlWordmark
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlType
import com.desklink.app.domain.model.Device
import com.desklink.app.presentation.AppViewModel

@Composable
fun DevicesScreen(
    container: AppContainer,
    appViewModel: AppViewModel,
    onOpenSession: () -> Unit
) {
    val viewModel: DevicesViewModel = viewModel(factory = DevicesViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var accountOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                DevicesEvent.OpenSession -> onOpenSession()
                is DevicesEvent.AuthExpired -> appViewModel.onAuthFailure(event.message)
                is DevicesEvent.Message -> appViewModel.showToast(event.text)
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DlColors.Canvas)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            DevicesTopBar(
                initials = state.account?.initials ?: "DL",
                refreshing = state.refreshing,
                onRefresh = { viewModel.refresh() },
                onAccount = { accountOpen = true }
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                val twoColumns = maxWidth >= 760.dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 980.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    Spacer(Modifier.height(30.dp))
                    DevicesHeader(state)
                    Spacer(Modifier.height(20.dp))

                    if (state.error != null) {
                        DlErrorBanner(
                            message = state.error.orEmpty(),
                            onDismiss = viewModel::dismissError
                        )
                        Spacer(Modifier.height(16.dp))
                    }

                    when {
                        state.loading && state.devices.isEmpty() -> {
                            DevicesSkeleton()
                        }

                        state.devices.isEmpty() -> {
                            EmptyDevices(onRefresh = { viewModel.refresh() })
                        }

                        else -> {
                            if (twoColumns) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        state.devices.filterIndexed { index, _ -> index % 2 == 0 }
                                            .forEach { device ->
                                                DeviceCard(
                                                    device = device,
                                                    connecting = state.connectingDeviceId == device.id,
                                                    onConnect = { viewModel.connect(device) }
                                                )
                                            }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        state.devices.filterIndexed { index, _ -> index % 2 == 1 }
                                            .forEach { device ->
                                                DeviceCard(
                                                    device = device,
                                                    connecting = state.connectingDeviceId == device.id,
                                                    onConnect = { viewModel.connect(device) }
                                                )
                                            }
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    state.devices.forEach { device ->
                                        DeviceCard(
                                            device = device,
                                            connecting = state.connectingDeviceId == device.id,
                                            onConnect = { viewModel.connect(device) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(34.dp))
                    HowItWorks()
                    Spacer(Modifier.height(32.dp))
                }
            }
        }

        if (accountOpen) {
            AccountSheet(
                state = state,
                onDismiss = { accountOpen = false },
                onClientNameChange = viewModel::setClientName,
                onSignOut = {
                    accountOpen = false
                    appViewModel.signOut()
                }
            )
        }
    }
}

@Composable
private fun DevicesTopBar(
    initials: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onAccount: () -> Unit
) {
    Column(Modifier.fillMaxWidth().background(DlColors.Surface)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 980.dp)
                    .height(62.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DlWordmark(size = 28.dp)
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = DlColors.InkTertiary,
                            strokeWidth = 1.6.dp
                        )
                    } else {
                        DlIconButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = "Refresh devices",
                            onClick = onRefresh
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                DlAvatar(
                    initials = initials,
                    size = 34.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onAccount)
                )
            }
        }
        DlHairline()
    }
}

@Composable
private fun DevicesHeader(state: DevicesUiState) {
    DlSectionLabel("LINKED DEVICES")
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Your PCs",
            style = DlType.Display,
            color = DlColors.Ink
        )
        Spacer(Modifier.width(12.dp))
        if (state.devices.isNotEmpty()) {
            DlStatusBadge(
                text = "${state.onlineCount} ONLINE",
                tone = if (state.onlineCount > 0) DlTone.ONLINE else DlTone.NEUTRAL
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = buildString {
                append("Signed in as ")
                append(state.account?.email ?: "your account")
                if (state.devices.isNotEmpty()) {
                    append(" · ")
                    append("${state.devices.size} linked")
                }
            },
            style = DlType.BodySmall,
            color = DlColors.InkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "This device: ${state.clientName}",
            style = DlType.MonoSmall,
            color = DlColors.InkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp).padding(start = 8.dp)
        )
    }
}

@Composable
private fun DevicesSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(2) {
            DlCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(DlColors.SurfaceSunken)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier
                                .height(14.dp)
                                .width(150.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(DlColors.SurfaceSunken)
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .height(10.dp)
                                .width(96.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(DlColors.SurfaceSunken)
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DlColors.SurfaceSunken)
                )
            }
        }
        Text(
            text = "Reading device registry…",
            style = DlType.MonoSmall,
            color = DlColors.InkFaint,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp)
        )
    }
}

@Composable
private fun EmptyDevices(onRefresh: () -> Unit) {
    DlEmptyState(
        icon = Icons.Outlined.DesktopWindows,
        title = "No PCs linked yet",
        body = "Start DeskLink on your Windows PC and sign in with this same account. " +
            "The PC will appear here — no port forwarding, no IP address to remember."
    )

    DlCard {
        StepRow("01", "Run DeskLink on your Windows PC")
        DlHairline()
        StepRow("02", "Sign in with this account")
        DlHairline()
        StepRow("03", "Approve this device on the PC")
    }
    Spacer(Modifier.height(16.dp))
    DlSecondaryButton(
        text = "Refresh devices",
        onClick = onRefresh,
        leadingIcon = Icons.Outlined.Refresh,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun StepRow(number: String, label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(number, style = DlType.MonoSmall, color = DlColors.Cobalt)
        Spacer(Modifier.width(12.dp))
        Text(label, style = DlType.Body, color = DlColors.InkMuted)
    }
}

@Composable
private fun DeviceCard(
    device: Device,
    connecting: Boolean,
    onConnect: () -> Unit
) {
    DlCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (device.online) DlColors.SurfaceSunken else DlColors.Surface)
                    .border(1.dp, DlColors.Hairline, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.DesktopWindows,
                    contentDescription = null,
                    tint = if (device.online) DlColors.InkMuted else DlColors.InkFaint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = DlType.Title,
                    color = if (device.online) DlColors.Ink else DlColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = device.formattedAddress.ifBlank { "No address" },
                        style = DlType.Mono,
                        color = DlColors.InkTertiary
                    )
                    if (device.requireApproval) {
                        Spacer(Modifier.width(8.dp))
                        DlChip(text = "approval", dotTone = DlTone.PENDING)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            DlStatusBadge(
                text = if (device.online) "ONLINE" else "OFFLINE",
                tone = if (device.online) DlTone.ONLINE else DlTone.NEUTRAL
            )
        }

        Spacer(Modifier.height(12.dp))
        DlHairline()
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.platformLabel + (device.hostname?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = DlType.BodySmall,
                    color = DlColors.InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val meta = if (device.online) {
                    device.stats?.takeIf { it.width > 0 }?.let {
                        "${it.width} × ${it.height}" + if (it.fps > 0) " · ${it.fps.toInt()} fps" else ""
                    } ?: "Ready to connect"
                } else {
                    device.lastSeenLabel
                }
                Text(
                    text = meta,
                    style = DlType.MonoSmall,
                    color = DlColors.InkFaint
                )
            }
            if (!device.appVersion.isNullOrBlank()) {
                DlChip("v${device.appVersion}")
            }
        }

        Spacer(Modifier.height(12.dp))
        DlPrimaryButton(
            text = if (device.online) "Connect" else "Offline",
            onClick = onConnect,
            enabled = device.online,
            loading = connecting,
            loadingText = "Starting…",
            height = 40.dp,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun HowItWorks() {
    DlHairline()
    Spacer(Modifier.height(18.dp))
    DlSectionLabel("HOW IT WORKS")
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = Icons.Outlined.Security,
            contentDescription = null,
            tint = DlColors.InkFaint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(15.dp)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = "Your PC dials out to the relay, so no router ports are opened. This app " +
                "reaches the same relay and can only see devices owned by your account. " +
                "Each session is scoped to one PC and ends when either side disconnects.",
            style = DlType.BodySmall,
            color = DlColors.InkTertiary
        )
    }
}

@Composable
private fun AccountSheet(
    state: DevicesUiState,
    onDismiss: () -> Unit,
    onClientNameChange: (String) -> Unit,
    onSignOut: () -> Unit
) {
    DlSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Account",
        subtitle = "Signed in to ${state.serverUrl}"
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DlAvatar(initials = state.account?.initials ?: "DL", size = 46.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = state.account?.displayName ?: "DeskLink account",
                    style = DlType.TitleSmall,
                    color = DlColors.Ink
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = state.account?.email.orEmpty(),
                    style = DlType.BodySmall,
                    color = DlColors.InkTertiary
                )
            }
        }

        DlSheetGroupLabel("This device")
        DlTextField(
            value = state.clientName,
            onValueChange = onClientNameChange,
            label = "Client name",
            hint = "shown on approval",
            placeholder = "My phone"
        )
        Spacer(Modifier.height(8.dp))
        DlNotice("The PC shows this name when this device asks to connect.")

        DlSheetGroupLabel("Relay")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Server", style = DlType.BodySmall, color = DlColors.InkTertiary)
            Spacer(Modifier.weight(1f))
            Text(
                text = state.serverUrl,
                style = DlType.MonoSmall,
                color = DlColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(2f)
            )
        }
        Spacer(Modifier.height(10.dp))

        Spacer(Modifier.height(14.dp))
        DlSheetDivider()
        DlSheetActionRow(
            icon = Icons.Outlined.Logout,
            title = "Sign out",
            subtitle = "Remove this account from the app",
            danger = true,
            onClick = onSignOut
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "DeskLink 1.0 · Android client",
            style = DlType.MonoSmall,
            color = DlColors.InkFaint,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

package com.desklink.app.presentation.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.desklink.app.AppContainer
import com.desklink.app.core.designsystem.component.DlCard
import com.desklink.app.core.designsystem.component.DlChip
import com.desklink.app.core.designsystem.component.DlErrorBanner
import com.desklink.app.core.designsystem.component.DlHairline
import com.desklink.app.core.designsystem.component.DlLinkButton
import com.desklink.app.core.designsystem.component.DlNotice
import com.desklink.app.core.designsystem.component.DlPasswordField
import com.desklink.app.core.designsystem.component.DlPrimaryButton
import com.desklink.app.core.designsystem.component.DlSectionLabel
import com.desklink.app.core.designsystem.component.DlStatusBadge
import com.desklink.app.core.designsystem.component.DlTextField
import com.desklink.app.core.designsystem.component.DlTone
import com.desklink.app.core.designsystem.component.DlWordmark
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlType
import com.desklink.app.presentation.AppViewModel

@Composable
fun AuthScreen(
    container: AppContainer,
    appViewModel: AppViewModel
) {
    val viewModel: AuthViewModel = viewModel(factory = AuthViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AuthEvent.Success -> {
                    appViewModel.onAuthenticated(event.result.token, event.result.account)
                    appViewModel.showToast(
                        if (event.created) {
                            "Account created. Welcome to DeskLink."
                        } else {
                            "Welcome back, ${event.result.account.displayName}."
                        }
                    )
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(DlColors.Canvas)
    ) {
        if (maxWidth >= 900.dp) {
            WideAuth(state, viewModel)
        } else {
            CompactAuth(state, viewModel)
        }
    }
}

@Composable
private fun WideAuth(state: AuthUiState, viewModel: AuthViewModel) {
    Row(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1.08f)
                .fillMaxHeight()
                .padding(horizontal = 56.dp, vertical = 40.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DlWordmark(size = 30.dp)
                Spacer(Modifier.weight(1f))
                DlChip("ANDROID 1.0")
            }
            Spacer(Modifier.weight(1f))
            DlSectionLabel("REMOTE DESKTOP")
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Your PC,\nwithin reach.",
                style = DlType.DisplayXl,
                color = DlColors.Ink
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "DeskLink carries your Windows desktop to this device through " +
                    "your own relay. Live screen, precise control, and power commands — " +
                    "without exposing your PC to the internet.",
                style = DlType.BodyLarge,
                color = DlColors.InkTertiary,
                modifier = Modifier.widthIn(max = 430.dp)
            )
            Spacer(Modifier.height(30.dp))
            TransportCard(modifier = Modifier.widthIn(max = 430.dp))
            Spacer(Modifier.weight(1f))
            DlHairline()
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("DESKLINK 1.0", style = DlType.Micro, color = DlColors.InkFaint)
                Spacer(Modifier.weight(1f))
                Text(
                    "WINDOWS HOST · ANDROID CLIENT",
                    style = DlType.Micro,
                    color = DlColors.InkFaint
                )
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(DlColors.Hairline)
        )

        Column(
            modifier = Modifier
                .weight(0.92f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 48.dp, vertical = 40.dp)
        ) {
            Spacer(Modifier.height(44.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AuthForm(
                    state = state,
                    viewModel = viewModel,
                    modifier = Modifier.widthIn(max = 392.dp)
                )
            }
            Spacer(Modifier.height(28.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(modifier = Modifier.widthIn(max = 392.dp)) {
                    TrustFooter()
                }
            }
        }
    }
}

@Composable
private fun CompactAuth(state: AuthUiState, viewModel: AuthViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DlWordmark(size = 28.dp)
            Spacer(Modifier.weight(1f))
            DlChip("v1.0")
        }
        Spacer(Modifier.height(46.dp))
        DlSectionLabel("REMOTE DESKTOP")
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Your PC,\nwithin reach.",
            style = DlType.Display,
            color = DlColors.Ink
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Live screen, mouse and keyboard, and power controls for your own PCs.",
            style = DlType.Body,
            color = DlColors.InkTertiary
        )
        Spacer(Modifier.height(30.dp))
        AuthForm(state = state, viewModel = viewModel)
        Spacer(Modifier.height(24.dp))
        TrustFooter()
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun AuthForm(
    state: AuthUiState,
    viewModel: AuthViewModel,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = if (state.isCreating) "Create your account" else "Sign in to DeskLink",
            style = DlType.Heading,
            color = DlColors.Ink
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = if (state.isCreating) {
                "One account links your phone, tablet, and PCs."
            } else {
                "Use the account that owns your linked PCs."
            },
            style = DlType.Body,
            color = DlColors.InkTertiary
        )

        AnimatedVisibility(
            visible = state.error != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column {
                Spacer(Modifier.height(16.dp))
                DlErrorBanner(
                    message = state.error.orEmpty(),
                    onDismiss = viewModel::dismissError
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        if (state.isCreating) {
            DlTextField(
                value = state.name,
                onValueChange = viewModel::setName,
                label = "Name",
                hint = "optional",
                placeholder = "How should we greet you?",
                enabled = !state.loading,
                imeAction = ImeAction.Next
            )
            Spacer(Modifier.height(14.dp))
        }

        DlTextField(
            value = state.email,
            onValueChange = viewModel::setEmail,
            label = "Email",
            placeholder = "you@example.com",
            error = state.emailError,
            enabled = !state.loading,
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next
        )
        Spacer(Modifier.height(14.dp))
        DlPasswordField(
            value = state.password,
            onValueChange = viewModel::setPassword,
            error = state.passwordError,
            enabled = !state.loading,
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() })
        )

        Spacer(Modifier.height(20.dp))
        DlPrimaryButton(
            text = if (state.isCreating) "Create account" else "Sign in",
            loadingText = if (state.isCreating) "Creating account…" else "Signing in…",
            onClick = viewModel::submit,
            loading = state.loading,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (state.isCreating) "Already have an account?" else "New to DeskLink?",
                style = DlType.BodySmall,
                color = DlColors.InkTertiary
            )
            DlLinkButton(
                text = if (state.isCreating) "Sign in" else "Create an account",
                onClick = viewModel::switchMode,
                enabled = !state.loading
            )
        }

        Spacer(Modifier.height(16.dp))
        DlHairline()
        ServerDisclosure(state, viewModel)
    }
}

@Composable
private fun ServerDisclosure(state: AuthUiState, viewModel: AuthViewModel) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !state.loading, onClick = viewModel::toggleServer)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Dns,
                contentDescription = null,
                tint = DlColors.InkFaint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text("Server", style = DlType.LabelSmall, color = DlColors.InkMuted)
            Spacer(Modifier.width(10.dp))
            Text(
                text = state.serverUrl,
                style = DlType.MonoSmall,
                color = DlColors.InkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (state.serverExpanded) "Hide" else "Change",
                style = DlType.LabelSmall,
                color = DlColors.Cobalt,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        AnimatedVisibility(
            visible = state.serverExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column {
                DlTextField(
                    value = state.serverUrl,
                    onValueChange = viewModel::setServerUrl,
                    label = "Relay address",
                    hint = "HTTP / HTTPS",
                    placeholder = "https://relay.example.com",
                    error = state.serverError,
                    enabled = !state.loading,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    leadingIcon = Icons.Outlined.Lan
                )
                Spacer(Modifier.height(8.dp))
                DlNotice(
                    text = "The app connects straight to this relay. In the Android emulator, " +
                        "10.0.2.2 reaches your computer's localhost.",
                    icon = Icons.Outlined.Lan
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun TransportCard(modifier: Modifier = Modifier) {
    DlCard(modifier = modifier, padding = 0.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DlSectionLabel("SESSION TRANSPORT")
            Spacer(Modifier.weight(1f))
            DlStatusBadge("ACCOUNT-SCOPED", DlTone.COBALT)
        }
        DlHairline()
        TransportRow("frames", "JPEG · adaptive 8–20 fps", Icons.Outlined.Lock)
        DlHairline()
        TransportRow("input", "mouse · keyboard · power", Icons.Outlined.Lock)
        DlHairline()
        TransportRow("transport", "authenticated WebSocket", Icons.Outlined.Lock)
    }
}

@Composable
private fun TransportRow(label: String, value: String, icon: ImageVector) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = DlType.MonoSmall, color = DlColors.InkFaint, modifier = Modifier.width(74.dp))
        Text(value, style = DlType.Mono, color = DlColors.InkMuted, modifier = Modifier.weight(1f))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = DlColors.InkFaint,
            modifier = Modifier.size(12.dp)
        )
    }
}

@Composable
private fun TrustFooter() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            tint = DlColors.InkFaint,
            modifier = Modifier.size(12.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "Sessions stay inside your relay. No inbound ports on your PC.",
            style = DlType.MonoSmall,
            color = DlColors.InkFaint
        )
    }
}

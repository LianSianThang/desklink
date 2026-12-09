package com.desklink.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.desklink.app.core.designsystem.component.DlToast
import com.desklink.app.core.designsystem.component.DlWordmark
import com.desklink.app.core.designsystem.theme.DeskLinkTheme
import com.desklink.app.core.designsystem.theme.DlColors
import com.desklink.app.core.designsystem.theme.DlType
import com.desklink.app.presentation.AppViewModel
import com.desklink.app.presentation.SessionState
import com.desklink.app.presentation.navigation.DeskLinkNavHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as DeskLinkApp).container
        setContent {
            DeskLinkTheme {
                DeskLinkRoot(container)
            }
        }
    }
}

@Composable
private fun DeskLinkRoot(container: AppContainer) {
    val appViewModel: AppViewModel = viewModel(factory = AppViewModel.factory(container))
    val sessionState by appViewModel.session.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DlColors.Canvas)
    ) {
        when (sessionState) {
            SessionState.Loading -> SplashScreen()
            else -> DeskLinkNavHost(
                container = container,
                appViewModel = appViewModel,
                sessionState = sessionState
            )
        }

        AppToastHost(
            viewModel = appViewModel,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 520.dp)
        )
    }
}

@Composable
private fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DlColors.Canvas),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DlWordmark(size = 42.dp)
            Spacer(Modifier.height(26.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = DlColors.InkTertiary,
                strokeWidth = 1.7.dp
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Securing your session…",
                style = DlType.MonoSmall,
                color = DlColors.InkFaint
            )
        }
    }
}

@Composable
private fun AppToastHost(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf<String?>(null) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.toasts.collectLatest { message ->
            text = message
            visible = true
            delay(3_000)
            visible = false
        }
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 }
    ) {
        Box(Modifier.fillMaxWidth()) {
            DlToast(
                message = text.orEmpty(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

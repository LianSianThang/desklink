package com.desklink.app.presentation.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.desklink.app.AppContainer
import com.desklink.app.presentation.AppViewModel
import com.desklink.app.presentation.SessionState
import com.desklink.app.presentation.auth.AuthScreen
import com.desklink.app.presentation.devices.DevicesScreen
import com.desklink.app.presentation.session.SessionScreen

object Routes {
    const val AUTH = "auth"
    const val DEVICES = "devices"
    const val SESSION = "session"
}

@Composable
fun DeskLinkNavHost(
    container: AppContainer,
    appViewModel: AppViewModel,
    sessionState: SessionState
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val startDestination = if (sessionState is SessionState.SignedIn) Routes.DEVICES else Routes.AUTH

    LaunchedEffect(sessionState) {
        val route = currentRoute
        when (sessionState) {
            is SessionState.SignedIn -> {
                if (route == Routes.AUTH) {
                    navController.navigate(Routes.DEVICES) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            is SessionState.SignedOut -> {
                if (route == Routes.DEVICES || route == Routes.SESSION) {
                    navController.navigate(Routes.AUTH) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            SessionState.Loading -> Unit
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { fadeIn(tween(220)) },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(160)) }
    ) {
        composable(Routes.AUTH) {
            AuthScreen(
                container = container,
                appViewModel = appViewModel
            )
        }
        composable(Routes.DEVICES) {
            DevicesScreen(
                container = container,
                appViewModel = appViewModel,
                onOpenSession = {
                    navController.navigate(Routes.SESSION) { launchSingleTop = true }
                }
            )
        }
        composable(Routes.SESSION) {
            SessionScreen(
                container = container,
                appViewModel = appViewModel,
                onClosed = { message ->
                    if (message != null) appViewModel.showToast(message)
                    val popped = navController.popBackStack(Routes.DEVICES, false)
                    if (!popped) {
                        navController.navigate(Routes.DEVICES) {
                            popUpTo(navController.graph.startDestinationId) { inclusive = true }
                        }
                    }
                }
            )
        }
    }
}

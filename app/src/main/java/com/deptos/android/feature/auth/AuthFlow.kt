package com.deptos.android.feature.auth

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.deptos.android.feature.shell.LoginRoute
import com.deptos.android.feature.shell.SignupRoute

@Composable
fun AuthFlow() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = LoginRoute) {
        composable<LoginRoute> {
            LoginScreen(onOpenSignup = { navController.navigate(SignupRoute) { launchSingleTop = true } })
        }
        composable<SignupRoute> {
            SignupScreen(onBack = { navController.popBackStack() })
        }
    }
}

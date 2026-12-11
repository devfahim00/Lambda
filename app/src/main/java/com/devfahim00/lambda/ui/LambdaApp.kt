package com.devfahim00.lambda.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

@Composable
fun LambdaApp(vm: AppViewModel) {
    val nav = rememberNavController()
    val idArg = listOf(navArgument("id") { type = NavType.StringType })
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(vm, onOpen = { nav.navigate("exam/$it") }, onProfiles = { nav.navigate("profiles") })
        }
        composable("profiles") {
            ProfileScreen(vm, onBack = { nav.popBackStack() })
        }
        composable("exam/{id}", arguments = idArg) { e ->
            ExamScreen(
                vm, e.arguments?.getString("id").orEmpty(),
                onBack = { nav.popBackStack() },
                onScan = { nav.navigate("scan/$it") },
                onOpenResult = { nav.navigate("result/$it") },
            )
        }
        composable("scan/{id}", arguments = idArg) { e ->
            ScanScreen(vm, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
        }
        composable("result/{id}", arguments = idArg) { e ->
            SavedResultScreen(vm, e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
        }
    }
}

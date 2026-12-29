package com.readnovel.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.readnovel.app.AppContainer

@Composable
fun ReadNovelNavHost(container: AppContainer) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "library") {
        composable("library") {
            LibraryScreen(
                container = container,
                onOpenBook = { bookId -> navController.navigate("reader/$bookId") },
                onOpenSettings = { navController.navigate("settings") },
            )
        }
        composable(
            route = "reader/{bookId}",
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            ReaderScreen(
                container = container,
                bookId = bookId,
                onBack = { navController.popBackStack() },
            )
        }
        composable("settings") {
            SettingsScreen(container = container, onBack = { navController.popBackStack() })
        }
    }
}

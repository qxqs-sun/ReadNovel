package com.readnovel.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.readnovel.app.AppContainer
import com.readnovel.app.R

/** Bottom-bar tabs in display order. 书桌 is the start destination, so it comes first. */
private enum class TopTab(val route: String, val label: String, val icon: Int) {
    DESK("desk", "书桌", R.drawable.ic_tab_desk),
    STUDY("library", "书房", R.drawable.ic_tab_study),
    SHELVES("shelves", "书柜", R.drawable.ic_tab_shelf),
}

@Composable
fun ReadNovelNavHost(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val topRoutes = TopTab.entries.map { it.route }.toSet()

    val switchTab: (String) -> Unit = { route ->
        if (currentRoute != route) {
            navController.navigate(route) {
                // Keep the start destination (书桌) on the back stack and save/restore tab state around it.
                popUpTo(TopTab.DESK.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            NavHost(navController = navController, startDestination = TopTab.DESK.route) {
                composable(TopTab.DESK.route) {
                    DeskScreen(
                        container = container,
                        onOpenBook = { bookId -> navController.navigate("reader/$bookId") },
                        onGoStudy = { switchTab(TopTab.STUDY.route) },
                    )
                }
                composable(TopTab.STUDY.route) {
                    LibraryScreen(
                        container = container,
                        onOpenBook = { bookId -> navController.navigate("reader/$bookId") },
                        onOpenSettings = { navController.navigate("settings") },
                    )
                }
                composable(TopTab.SHELVES.route) {
                    ShelvesScreen(
                        container = container,
                        onOpenShelf = { shelfId -> navController.navigate("shelf/$shelfId") },
                        onGoStudy = { switchTab(TopTab.STUDY.route) },
                    )
                }
                composable(
                    route = "shelf/{shelfId}",
                    arguments = listOf(navArgument("shelfId") { type = NavType.StringType }),
                ) { entry ->
                    val shelfId = entry.arguments?.getString("shelfId").orEmpty()
                    ShelfDetailScreen(
                        container = container,
                        shelfId = shelfId,
                        onOpenBook = { bookId -> navController.navigate("reader/$bookId") },
                        onBack = { navController.popBackStack() },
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
        if (currentRoute != null && currentRoute in topRoutes) {
            ReadNovelBottomBar(currentRoute = currentRoute, onSelect = switchTab)
        }
    }
}

@Composable
private fun ReadNovelBottomBar(currentRoute: String, onSelect: (String) -> Unit) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        TopTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = currentRoute == tab.route,
                onClick = { onSelect(tab.route) },
                icon = { Icon(painterResource(tab.icon), contentDescription = tab.label) },
                label = { Text(tab.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

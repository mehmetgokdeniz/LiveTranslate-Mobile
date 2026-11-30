package com.livetranslate.mobile.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.livetranslate.mobile.ui.auth.PermissionWizardScreen
import com.livetranslate.mobile.ui.history.HistoryDetailScreen
import com.livetranslate.mobile.ui.history.HistoryScreen
import com.livetranslate.mobile.ui.home.HomeScreen
import com.livetranslate.mobile.ui.library.GlossaryEditorScreen
import com.livetranslate.mobile.ui.library.LibraryScreen
import com.livetranslate.mobile.ui.settings.OverlayStyleScreen
import com.livetranslate.mobile.ui.settings.SelfHostedConfigScreen
import com.livetranslate.mobile.ui.settings.SettingsScreen
import com.livetranslate.mobile.ui.theme.LiveTranslateColors

private data class BottomNavTab(val route: String, val label: String, val icon: ImageVector)

private val MAIN_TABS =
    listOf(
        BottomNavTab(AppRoutes.HOME, "Ana Sayfa", Icons.Filled.Home),
        BottomNavTab(AppRoutes.HISTORY, "Geçmiş", Icons.Filled.History),
        BottomNavTab(AppRoutes.LIBRARY, "Sözlük", Icons.Filled.Book),
        BottomNavTab(AppRoutes.SETTINGS, "Ayarlar", Icons.Filled.Settings),
    )

@Composable
fun LiveTranslateAppShell(startDestination: String = AppRoutes.HOME) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = MAIN_TABS.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                AppBottomNavigationBar(navController = navController, currentRoute = currentRoute)
            }
        },
    ) { innerPadding ->
        LiveTranslateNavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
    }
}

@Composable
private fun AppBottomNavigationBar(
    navController: NavHostController,
    currentRoute: String?,
) {
    NavigationBar(containerColor = LiveTranslateColors.BgSurfaceDark) {
        MAIN_TABS.forEach { tab ->
            NavigationBarItem(
                selected = currentRoute == tab.route,
                onClick = {
                    navController.navigate(tab.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                colors =
                    NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = LiveTranslateColors.SwatchGoldenOchre,
                        indicatorColor = LiveTranslateColors.SwatchRoseMagenta,
                        unselectedIconColor = LiveTranslateColors.TextSecondaryDark,
                        unselectedTextColor = LiveTranslateColors.TextSecondaryDark,
                    ),
                icon = { Icon(tab.icon, contentDescription = tab.label) },
                label = { Text(tab.label) },
            )
        }
    }
}

@Composable
private fun LiveTranslateNavHost(
    navController: NavHostController,
    startDestination: String,
    modifier: Modifier = Modifier,
) {
    NavHost(navController = navController, startDestination = startDestination, modifier = modifier) {
        composable(AppRoutes.PERMISSIONS) {
            PermissionWizardScreen(onComplete = { navController.popBackStack() })
        }
        composable(AppRoutes.HOME) {
            HomeScreen(
                onOpenSelfHostedConfig = { navController.navigate(AppRoutes.SELF_HOSTED) },
                onOpenOverlayStyle = { navController.navigate(AppRoutes.OVERLAY_STYLE) },
            )
        }
        composable(AppRoutes.HISTORY) {
            HistoryScreen(onOpenDetail = { id -> navController.navigate(AppRoutes.historyDetail(id)) })
        }
        composable(
            route = AppRoutes.HISTORY_DETAIL,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
        ) { entry ->
            val sessionId = entry.arguments?.getString("sessionId").orEmpty()
            HistoryDetailScreen(sessionId = sessionId, onBack = { navController.popBackStack() })
        }
        composable(AppRoutes.LIBRARY) {
            LibraryScreen(
                onCreateGlossary = { navController.navigate(AppRoutes.glossaryEditor(null)) },
                onEditGlossary = { id -> navController.navigate(AppRoutes.glossaryEditor(id)) },
            )
        }
        composable(
            route = AppRoutes.GLOSSARY_EDITOR,
            arguments = listOf(navArgument("glossaryId") { type = NavType.StringType }),
        ) { entry ->
            val raw = entry.arguments?.getString("glossaryId")
            val resolved = raw?.takeUnless { it == AppRoutes.NEW_GLOSSARY_SENTINEL }
            GlossaryEditorScreen(glossaryId = resolved, onBack = { navController.popBackStack() })
        }
        composable(AppRoutes.SETTINGS) {
            SettingsScreen(
                onOpenSelfHosted = { navController.navigate(AppRoutes.SELF_HOSTED) },
                onOpenOverlayStyle = { navController.navigate(AppRoutes.OVERLAY_STYLE) },
                onOpenPermissionWizard = { navController.navigate(AppRoutes.PERMISSIONS) },
            )
        }
        composable(AppRoutes.SELF_HOSTED) { SelfHostedConfigScreen(onBack = { navController.popBackStack() }) }
        composable(AppRoutes.OVERLAY_STYLE) { OverlayStyleScreen(onBack = { navController.popBackStack() }) }
    }
}

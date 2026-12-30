package com.smartinvest.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smartinvest.ui.holdings.HoldingDetailScreen
import com.smartinvest.ui.holdings.HoldingsScreen
import com.smartinvest.ui.importer.ImportScreen
import com.smartinvest.ui.planning.PlanningScreen
import com.smartinvest.ui.settings.SettingsScreen

private enum class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    HOLDINGS("holdings", "Tenencias", Icons.Rounded.AccountBalanceWallet),
    IMPORT("import", "Importar", Icons.Rounded.UploadFile),
    PLANNING("planning", "Planificar", Icons.Rounded.PieChart),
    SETTINGS("settings", "Ajustes", Icons.Rounded.Settings),
}

private const val ROUTE_HOLDING_DETAIL = "holding/{symbol}?manualId={manualId}"

@Composable
fun SmartInvestNavHost() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showBottomBar = BottomTab.entries.any { tab ->
        currentDestination?.hierarchy?.any { it.route == tab.route } == true
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    BottomTab.entries.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BottomTab.HOLDINGS.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(BottomTab.HOLDINGS.route) {
                HoldingsScreen(
                    onOpenHolding = { symbol, manualId ->
                        val query = manualId?.let { "?manualId=$it" }.orEmpty()
                        navController.navigate("holding/${Uri.encode(symbol)}$query")
                    },
                    onOpenImport = { navigateToTab(BottomTab.IMPORT.route) },
                )
            }
            composable(
                route = ROUTE_HOLDING_DETAIL,
                arguments = listOf(
                    navArgument("symbol") { type = NavType.StringType },
                    navArgument("manualId") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
            ) {
                HoldingDetailScreen(onBack = { navController.popBackStack() })
            }
            composable(BottomTab.IMPORT.route) {
                ImportScreen(onOpenHoldings = { navigateToTab(BottomTab.HOLDINGS.route) })
            }
            composable(BottomTab.PLANNING.route) {
                PlanningScreen()
            }
            composable(BottomTab.SETTINGS.route) {
                SettingsScreen()
            }
        }
    }
}

package com.smartinvest.ui.navigation

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smartinvest.ui.alerts.AlertsScreen
import com.smartinvest.ui.analytics.AnalyticsScreen
import com.smartinvest.ui.dashboard.DashboardScreen
import com.smartinvest.ui.household.ExpenseEditorScreen
import com.smartinvest.ui.household.ExpenseReportScreen
import com.smartinvest.ui.household.ExpenseSearchScreen
import com.smartinvest.ui.household.FundMovementScreen
import com.smartinvest.ui.household.HouseholdScreen
import com.smartinvest.ui.household.PaymentAgendaScreen
import com.smartinvest.ui.household.PaymentCalendarScreen
import com.smartinvest.ui.household.ReceiptImportScreen
import com.smartinvest.ui.importer.ImportScreen
import com.smartinvest.ui.investments.BondDetailScreen
import com.smartinvest.ui.investments.DailyInterestScreen
import com.smartinvest.ui.investments.DollarSeasonalityScreen
import com.smartinvest.ui.investments.FundEvaluatorScreen
import com.smartinvest.ui.investments.ComparaTasasScreen
import com.smartinvest.ui.investments.HoldingEditorScreen
import com.smartinvest.ui.investments.HoldingDetailScreen
import com.smartinvest.ui.investments.InstrumentDetailScreen
import com.smartinvest.ui.investments.InvestmentsScreen
import com.smartinvest.ui.investments.PortfolioReconciliationScreen
import com.smartinvest.ui.planning.EmergencyScreen
import com.smartinvest.ui.planning.SalaryScreen
import com.smartinvest.ui.rebalancing.RebalancingScreen
import com.smartinvest.ui.rebalancing.RemScreen
import com.smartinvest.ui.settings.SettingsScreen
import com.smartinvest.ui.theme.Amber
import com.smartinvest.ui.theme.Emerald
import com.smartinvest.ui.theme.PlexMono
import com.smartinvest.ui.theme.Surface
import com.smartinvest.ui.theme.TextSecondary
import java.time.YearMonth

object Routes {
    const val DASHBOARD = "dashboard"
    const val HOUSEHOLD = "household"
    const val INVESTMENTS = "investments"
    const val SETTINGS = "settings"

    const val EXPENSE_EDITOR = "expense_editor/{month}?expenseId={expenseId}"
    const val FUND_EDITOR = "fund_editor/{month}"
    const val HOLDING_EDITOR = "holding_editor/{holdingId}"
    const val HOLDING_DETAIL = "holding_detail/{holdingId}"
    const val ANALYTICS = "analytics"
    const val SALARY = "salary"
    const val EMERGENCY = "emergency"
    const val ALERTS = "alerts"
    const val IMPORT = "import"
    const val DAILY_INTEREST = "daily_interest"
    const val INSTRUMENT_DETAIL = "instrument_detail/{holdingId}"
    const val REBALANCING = "rebalancing"
    const val REM = "rem"
    const val RECEIPT_IMPORT = "receipt_import/{receiptPath}"
    const val PAYMENT_AGENDA = "payment_agenda"
    const val PAYMENT_CALENDAR = "payment_calendar"
    const val EXPENSE_SEARCH = "expense_search"
    const val EXPENSE_REPORT = "expense_report"
    const val PORTFOLIO_RECONCILIATION = "portfolio_reconciliation"
    const val FUND_EVALUATOR = "fund_evaluator"
    const val COMPARATASAS = "comparatasas"
    const val BOND_DETAIL = "bond_detail/{holdingId}"
    const val DOLLAR_SEASONALITY = "dollar_seasonality"

    fun expenseEditor(month: YearMonth, expenseId: Long = 0L): String =
        "expense_editor/$month?expenseId=$expenseId"
    fun fundEditor(month: YearMonth): String = "fund_editor/$month"
    fun holdingEditor(holdingId: Long = 0L): String = "holding_editor/$holdingId"
    fun holdingDetail(holdingId: Long): String = "holding_detail/$holdingId"
    fun bondDetail(holdingId: Long): String = "bond_detail/$holdingId"
    fun instrumentDetail(holdingId: Long = 0L): String = "instrument_detail/$holdingId"
    fun receiptImport(path: String): String = "receipt_import/${Uri.encode(path)}"
}

private data class Tab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val tabs = listOf(
    Tab(Routes.DASHBOARD, "Inicio", Icons.Rounded.Home),
    Tab(Routes.HOUSEHOLD, "Hogar", Icons.Rounded.ShoppingBasket),
    Tab(Routes.INVESTMENTS, "Cartera", Icons.Rounded.AccountBalanceWallet),
    Tab(Routes.SETTINGS, "Ajustes", Icons.Rounded.Settings),
)

private val secondaryTitles = mapOf(
    Routes.EXPENSE_EDITOR to "Nuevo gasto",
    Routes.FUND_EDITOR to "Fondo común",
    Routes.HOLDING_EDITOR to "Activo",
    Routes.HOLDING_DETAIL to "Activo y movimientos",
    Routes.ANALYTICS to "Analítica",
    Routes.SALARY to "Repartir sueldo",
    Routes.EMERGENCY to "Rescate de emergencia",
    Routes.ALERTS to "Alertas",
    Routes.IMPORT to "Importar datos",
    Routes.DAILY_INTEREST to "Intereses día a día",
    Routes.INSTRUMENT_DETAIL to "Evolución de instrumentos",
    Routes.REBALANCING to "Asistente macro",
    Routes.REM to "Comparador REM",
    Routes.RECEIPT_IMPORT to "Importar comprobante",
    Routes.PAYMENT_AGENDA to "Agenda de pagos",
    Routes.PAYMENT_CALENDAR to "Calendario de pagos",
    Routes.EXPENSE_SEARCH to "Buscar gastos",
    Routes.EXPENSE_REPORT to "Reportes de gastos",
    Routes.PORTFOLIO_RECONCILIATION to "Ajuste y control de cartera",
    Routes.FUND_EVALUATOR to "Evaluador FCI",
    Routes.COMPARATASAS to "Resumen ComparaTasas",
    Routes.BOND_DETAIL to "Bono soberano USD",
    Routes.DOLLAR_SEASONALITY to "Estacionalidad del dólar",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartInvestNavHost(
    sharedReceiptPath: String? = null,
    onSharedReceiptHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    // Keeps the bootstrap/sync triggers alive while the app is open.
    androidx.hilt.navigation.compose.hiltViewModel<com.smartinvest.ui.app.AppViewModel>()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    val isTopLevel = tabs.any { it.route == route }

    LaunchedEffect(sharedReceiptPath) {
        val path = sharedReceiptPath ?: return@LaunchedEffect
        navController.navigate(Routes.receiptImport(path))
        onSharedReceiptHandled()
    }

    fun navigateTopLevel(target: String) {
        navController.navigate(target) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (isTopLevel) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = Surface,
                        tonalElevation = 0.dp,
                    ) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = route == tab.route,
                                onClick = { navigateTopLevel(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = {
                                    Text(
                                        tab.label.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Emerald,
                                    selectedTextColor = Emerald,
                                    indicatorColor = Emerald.copy(alpha = 0.12f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                ),
                            )
                        }
                    }
                }
            }
        },
        topBar = {
            if (!isTopLevel) {
                val title = secondaryTitles.entries
                    .firstOrNull { (pattern, _) -> route?.startsWith(pattern.substringBefore("{")) == true }
                    ?.value
                    ?: "SmartInvest"
                TopAppBar(
                    title = {
                        Text(
                            title.uppercase(),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.12.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Volver",
                                tint = Amber,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            } else {
                BrandBar()
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.DASHBOARD,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Routes.DASHBOARD) {
                DashboardScreen(
                    onNewExpense = { navController.navigate(Routes.expenseEditor(YearMonth.now())) },
                    onFundMovement = { navController.navigate(Routes.fundEditor(YearMonth.now())) },
                    onOpenHousehold = { navigateTopLevel(Routes.HOUSEHOLD) },
                    onOpenInvestments = { navigateTopLevel(Routes.INVESTMENTS) },
                    onOpenAlerts = { navController.navigate(Routes.ALERTS) },
                    onOpenSalary = { navController.navigate(Routes.SALARY) },
                    onOpenEmergency = { navController.navigate(Routes.EMERGENCY) },
                    onOpenAnalytics = { navController.navigate(Routes.ANALYTICS) },
                    onOpenExpenseSearch = { navController.navigate(Routes.EXPENSE_SEARCH) },
                    onOpenExpenseReport = { navController.navigate(Routes.EXPENSE_REPORT) },
                    onOpenPortfolioReconciliation = { navController.navigate(Routes.PORTFOLIO_RECONCILIATION) },
                    onOpenRem = { navController.navigate(Routes.REM) },
                    onOpenPaymentCalendar = { navController.navigate(Routes.PAYMENT_CALENDAR) },
                    onOpenComparaTasas = { navController.navigate(Routes.COMPARATASAS) },
                )
            }

            composable(Routes.HOUSEHOLD) {
                HouseholdScreen(
                    onNewExpense = { month -> navController.navigate(Routes.expenseEditor(month)) },
                    onEditExpense = { month, expenseId ->
                        navController.navigate(Routes.expenseEditor(month, expenseId))
                    },
                    onFundMovement = { month -> navController.navigate(Routes.fundEditor(month)) },
                    onOpenSettings = { navigateTopLevel(Routes.SETTINGS) },
                    onOpenPaymentAgenda = { navController.navigate(Routes.PAYMENT_AGENDA) },
                    onOpenPaymentCalendar = { navController.navigate(Routes.PAYMENT_CALENDAR) },
                    onOpenExpenseSearch = { navController.navigate(Routes.EXPENSE_SEARCH) },
                    onOpenExpenseReport = { navController.navigate(Routes.EXPENSE_REPORT) },
                )
            }

            composable(Routes.EXPENSE_SEARCH) {
                ExpenseSearchScreen(
                    onEditExpense = { month, expenseId ->
                        navController.navigate(Routes.expenseEditor(month, expenseId))
                    },
                )
            }

            composable(Routes.EXPENSE_REPORT) {
                ExpenseReportScreen(
                    onEditExpense = { month, expenseId ->
                        navController.navigate(Routes.expenseEditor(month, expenseId))
                    },
                )
            }

            composable(Routes.PAYMENT_AGENDA) {
                PaymentAgendaScreen(
                    onOpenCalendar = { navController.navigate(Routes.PAYMENT_CALENDAR) },
                )
            }

            composable(Routes.PAYMENT_CALENDAR) {
                PaymentCalendarScreen()
            }

            composable(Routes.INVESTMENTS) {
                InvestmentsScreen(
                    onAddHolding = { navController.navigate(Routes.holdingEditor()) },
                    onEditHolding = { id -> navController.navigate(Routes.holdingEditor(id)) },
                    onOpenAnalytics = { navController.navigate(Routes.ANALYTICS) },
                    onOpenSalary = { navController.navigate(Routes.SALARY) },
                    onOpenEmergency = { navController.navigate(Routes.EMERGENCY) },
                    onOpenDailyInterest = { navController.navigate(Routes.DAILY_INTEREST) },
                    onOpenInstrumentDetail = { holdingId -> navController.navigate(Routes.instrumentDetail(holdingId)) },
                    onOpenHoldingDetail = { holdingId -> navController.navigate(Routes.holdingDetail(holdingId)) },
                    onOpenRebalancing = { navController.navigate(Routes.REBALANCING) },
                    onOpenReconciliation = { navController.navigate(Routes.PORTFOLIO_RECONCILIATION) },
                    onOpenFundEvaluator = { navController.navigate(Routes.FUND_EVALUATOR) },
                    onOpenComparaTasas = { navController.navigate(Routes.COMPARATASAS) },
                    onOpenRem = { navController.navigate(Routes.REM) },
                    onOpenBondDetail = { holdingId -> navController.navigate(Routes.bondDetail(holdingId)) },
                    onOpenDollarSeasonality = { navController.navigate(Routes.DOLLAR_SEASONALITY) },
                )
            }

            composable(
                route = Routes.BOND_DETAIL,
                arguments = listOf(navArgument("holdingId") { type = NavType.StringType }),
            ) {
                BondDetailScreen(
                    onEditHolding = { id -> navController.navigate(Routes.holdingEditor(id)) },
                    onOpenMovements = { id -> navController.navigate(Routes.holdingDetail(id)) },
                )
            }

            composable(Routes.DOLLAR_SEASONALITY) {
                DollarSeasonalityScreen()
            }

            composable(Routes.FUND_EVALUATOR) {
                FundEvaluatorScreen()
            }

            composable(Routes.COMPARATASAS) {
                ComparaTasasScreen()
            }

            composable(Routes.PORTFOLIO_RECONCILIATION) {
                PortfolioReconciliationScreen(
                    onEditHolding = { id -> navController.navigate(Routes.holdingEditor(id)) },
                    onOpenDailyInterest = { navController.navigate(Routes.DAILY_INTEREST) },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(onOpenImport = { navController.navigate(Routes.IMPORT) })
            }

            composable(
                route = Routes.EXPENSE_EDITOR,
                arguments = listOf(
                    navArgument("month") { type = NavType.StringType },
                    navArgument("expenseId") {
                        type = NavType.StringType
                        defaultValue = "0"
                    },
                ),
            ) {
                ExpenseEditorScreen(
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }

            composable(
                route = Routes.FUND_EDITOR,
                arguments = listOf(navArgument("month") { type = NavType.StringType }),
            ) {
                FundMovementScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.HOLDING_EDITOR,
                arguments = listOf(navArgument("holdingId") { type = NavType.StringType }),
            ) {
                HoldingEditorScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.HOLDING_DETAIL,
                arguments = listOf(navArgument("holdingId") { type = NavType.StringType }),
            ) {
                HoldingDetailScreen(
                    onEditHolding = { id -> navController.navigate(Routes.holdingEditor(id)) },
                )
            }

            composable(Routes.ANALYTICS) {
                AnalyticsScreen(
                    onOpenDailyInterest = { navController.navigate(Routes.DAILY_INTEREST) },
                    onOpenInstrumentDetail = { navController.navigate(Routes.instrumentDetail(0L)) },
                )
            }

            composable(Routes.DAILY_INTEREST) {
                DailyInterestScreen()
            }

            composable(Routes.REBALANCING) {
                RebalancingScreen(
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenRem = { navController.navigate(Routes.REM) },
                )
            }

            composable(Routes.REM) {
                RemScreen()
            }

            composable(
                route = Routes.INSTRUMENT_DETAIL,
                arguments = listOf(navArgument("holdingId") { type = NavType.StringType }),
            ) {
                InstrumentDetailScreen(
                    onEditHolding = { id -> navController.navigate(Routes.holdingEditor(id)) },
                    onAddHolding = { navController.navigate(Routes.holdingEditor()) },
                )
            }

            composable(Routes.SALARY) {
                SalaryScreen(onOpenSettings = { navController.navigate(Routes.SETTINGS) })
            }

            composable(Routes.EMERGENCY) {
                EmergencyScreen()
            }

            composable(Routes.ALERTS) {
                AlertsScreen()
            }

            composable(Routes.IMPORT) {
                ImportScreen(
                    onReceiptReady = { path -> navController.navigate(Routes.receiptImport(path)) },
                )
            }

            composable(
                route = Routes.RECEIPT_IMPORT,
                arguments = listOf(navArgument("receiptPath") { type = NavType.StringType }),
            ) {
                ReceiptImportScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}

/**
 * Slim terminal-style brand bar shown on the four top-level tabs, mirroring the
 * BondTerminal wordmark strip.
 */
@Composable
private fun BrandBar() {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .background(Emerald),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                "SMART",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = PlexMono,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.16.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "INVEST",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = PlexMono,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.16.sp,
                ),
                color = Emerald,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "ARG · TERMINAL",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}


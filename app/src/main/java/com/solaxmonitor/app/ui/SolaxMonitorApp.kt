package com.solaxmonitor.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.solaxmonitor.app.R
import com.solaxmonitor.app.ui.audit.AuditLogScreen
import com.solaxmonitor.app.ui.dashboard.DashboardScreen
import com.solaxmonitor.app.ui.dashboard.DetailsScreen
import com.solaxmonitor.app.ui.dashboard.EnergyPart
import com.solaxmonitor.app.ui.history.HistoryScreen
import com.solaxmonitor.app.ui.settings.FlowSettingsScreen
import com.solaxmonitor.app.ui.settings.InverterPickerScreen
import com.solaxmonitor.app.ui.settings.SettingsScreen
import com.solaxmonitor.app.ui.setup.KeptCredentialsScreen
import com.solaxmonitor.app.ui.setup.SetupScreen

private enum class Tab(val route: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    Dashboard("dashboard", R.string.nav_dashboard, R.drawable.ic_dashboard),
    History("history", R.string.nav_history, R.drawable.ic_history),
    Settings("settings", R.string.nav_settings, R.drawable.ic_settings),
}

private const val REPLACE_CREDENTIALS_ROUTE = "settings/credentials"
private const val INVERTER_ROUTE = "settings/inverter"
private const val AUDIT_LOG_ROUTE = "settings/audit"
private const val FLOW_SETTINGS_ROUTE = "settings/flow"

private fun detailsRoute(part: EnergyPart) = "dashboard/${part.name}"

@Composable
fun SolaxMonitorApp(viewModel: AppViewModel = hiltViewModel()) {
    val start by viewModel.start.collectAsStateWithLifecycle()
    if (start == StartState.Ready) {
        TabbedApp()
    } else {
        Scaffold { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                when (start) {
                    StartState.AskAboutKept -> {
                        val error by viewModel.keptError.collectAsStateWithLifecycle()
                        KeptCredentialsScreen(error, viewModel::useKeptCredentials, viewModel::deleteKeptCredentials)
                    }
                    StartState.Setup -> SetupScreen(onBack = null)
                    else -> LoadingScreen()
                }
            }
        }
    }
}

@Composable
private fun TabbedApp() {
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val route = currentEntry?.destination?.route

    Scaffold(
        bottomBar = {
            if (route == null || Tab.entries.any { it.route == route }) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        // Only the screen on top may go back, so a quick double tap on Back cannot also close the screen below.
        fun backFrom(screen: String): () -> Unit = {
            if (navController.currentDestination?.route == screen) navController.popBackStack()
        }
        fun open(screen: String): () -> Unit = { navController.navigate(screen) { launchSingleTop = true } }
        NavHost(
            navController,
            startDestination = Tab.Dashboard.route,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Tab.Dashboard.route) {
                DashboardScreen(
                    onReplaceCredentials = open(REPLACE_CREDENTIALS_ROUTE),
                    onChooseInverter = open(INVERTER_ROUTE),
                    onOpen = { open(detailsRoute(it))() },
                )
            }
            EnergyPart.entries.forEach { part ->
                composable(detailsRoute(part)) {
                    DetailsScreen(
                        part,
                        onBack = backFrom(detailsRoute(part)),
                        onReplaceCredentials = open(REPLACE_CREDENTIALS_ROUTE),
                        onChooseInverter = open(INVERTER_ROUTE),
                    )
                }
            }
            composable(Tab.History.route) {
                HistoryScreen(
                    onReplaceCredentials = open(REPLACE_CREDENTIALS_ROUTE),
                    onChooseInverter = open(INVERTER_ROUTE),
                )
            }
            composable(Tab.Settings.route) {
                SettingsScreen(
                    onReplaceCredentials = open(REPLACE_CREDENTIALS_ROUTE),
                    onChooseInverter = open(INVERTER_ROUTE),
                    onOpenAuditLog = open(AUDIT_LOG_ROUTE),
                    onOpenFlowSettings = open(FLOW_SETTINGS_ROUTE),
                )
            }
            composable(REPLACE_CREDENTIALS_ROUTE) { SetupScreen(onBack = backFrom(REPLACE_CREDENTIALS_ROUTE)) }
            composable(INVERTER_ROUTE) { InverterPickerScreen(onBack = backFrom(INVERTER_ROUTE)) }
            composable(FLOW_SETTINGS_ROUTE) { FlowSettingsScreen(onBack = backFrom(FLOW_SETTINGS_ROUTE)) }
            composable(AUDIT_LOG_ROUTE) { AuditLogScreen(onBack = backFrom(AUDIT_LOG_ROUTE)) }
        }
    }
}

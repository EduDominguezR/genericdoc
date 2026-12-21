package com.genericdoc.app.ui.navigation.routes

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.genericdoc.app.ui.navigation.Routes
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.settings.SettingsScreen

internal fun NavGraphBuilder.registerSettingsRoute(
    navController: NavHostController,
    viewModel: ScanViewModel
) {
    composable(Routes.SETTINGS) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        SettingsScreen(
            state = state,
            onSelectTheme = viewModel::setThemeMode,
            onSelectCaptureQuality = viewModel::setCaptureQuality,
            onToggleAutoCapture = viewModel::setAutoCaptureEnabled,
            onToggleAutoAdjust = viewModel::setAutoAdjustEnabled,
            onSelectDefaultFilter = viewModel::setDefaultFilterPreset,
            onSelectPdfCompression = viewModel::setPdfCompression,
            onSelectDefaultPageSize = viewModel::setDefaultPageSize,
            onSelectDefaultFormat = viewModel::setDefaultFormat,
            onToggleDefaultOcr = viewModel::setDefaultIncludeOcr,
            onToggleGenericDocStamp = viewModel::setGenericDocStampEnabled,
            onOpenTutorial = { navController.navigate(Routes.TUTORIAL) { launchSingleTop = true } },
            onCheckUpdatesNow = viewModel::checkForUpdates,
            onCancelUpdateCheck = viewModel::cancelUpdateCheck
        )
    }
}

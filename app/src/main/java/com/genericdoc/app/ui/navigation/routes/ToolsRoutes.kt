package com.genericdoc.app.ui.navigation.routes

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.pdftools.PdfToolsScreen
import com.genericdoc.app.pdftools.PdfToolsViewModel
import com.genericdoc.app.ui.navigation.Routes
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.spike.DebugSpikeProvider
import com.genericdoc.app.ui.tutorial.TutorialScreen

internal fun NavGraphBuilder.registerToolsRoutes(
    navController: NavHostController,
    viewModel: ScanViewModel,
    pdfToolsViewModel: PdfToolsViewModel
) {
    composable(Routes.TUTORIAL) {
        TutorialScreen(
            onSkipOrFinish = {
                viewModel.completeTutorial()
                if (!navController.popBackStack()) {
                    navController.navigate(Routes.LIBRARY) { launchSingleTop = true }
                }
            },
            onPracticeSample = {
                viewModel.startPracticeWithSampleDoc {
                    navController.navigate(Routes.EDIT) {
                        popUpTo(Routes.TUTORIAL) { inclusive = true }
                    }
                }
            }
        )
    }

    composable(Routes.PDF_TOOLS) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        PdfToolsScreen(
            toolsViewModel = pdfToolsViewModel,
            libraryDocuments = state.library.documents,
            onBack = { navController.popBackStack() }
        )
    }

    if (BuildConfig.DEBUG && DebugSpikeProvider.isSpikeEnabled) {
        composable(Routes.SPIKE) {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            DebugSpikeProvider.SpikeDestination(
                spike = state.spike,
                availableLangs = state.save.availableLanguages,
                onRunSpike = viewModel::runPhase0Spike,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

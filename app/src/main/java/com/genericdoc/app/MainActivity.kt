package com.genericdoc.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.crash.CrashHandler
import com.genericdoc.app.pdftools.PdfToolsViewModel
import com.genericdoc.app.ui.components.CrashRecoveryScreen
import com.genericdoc.app.ui.navigation.GenericDocNavHost
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.spike.DebugSpikeProvider
import com.genericdoc.app.ui.theme.GenericDocTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ScanViewModel by viewModels()
    private val pdfToolsViewModel: PdfToolsViewModel by viewModels()
    private var pendingIncomingPdfUri by mutableStateOf<Uri?>(null)
    private var pendingOpenSpike by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingIncomingPdfUri = extractPdfUri(intent)
        pendingOpenSpike = shouldOpenDebugSpike(intent)
        setContent {
            val themeMode by viewModel.themeModeFlow.collectAsStateWithLifecycle()
            var pendingCrashLog by remember { mutableStateOf(CrashHandler.readPendingCrashLog(filesDir)) }

            GenericDocTheme(themeMode = themeMode) {
                val crashText = pendingCrashLog
                if (crashText != null) {
                    CrashRecoveryScreen(
                        crashReport = crashText,
                        onContinueToApp = {
                            CrashHandler.clearCrashLog(filesDir)
                            pendingCrashLog = null
                        }
                    )
                } else {
                    GenericDocNavHost(
                        viewModel = viewModel,
                        pdfToolsViewModel = pdfToolsViewModel,
                        pendingIncomingPdfUri = pendingIncomingPdfUri,
                        onClearIncomingPdfUri = { pendingIncomingPdfUri = null },
                        pendingOpenSpike = pendingOpenSpike,
                        onClearOpenSpike = { pendingOpenSpike = false }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractPdfUri(intent)?.let { uri ->
            pendingIncomingPdfUri = uri
        }
        if (shouldOpenDebugSpike(intent)) {
            pendingOpenSpike = true
        }
    }

    private fun shouldOpenDebugSpike(intent: Intent?): Boolean {
        if (!BuildConfig.DEBUG || !DebugSpikeProvider.isSpikeEnabled || intent == null) return false
        return intent.action == ACTION_DEBUG_SPIKE || intent.getBooleanExtra(EXTRA_OPEN_SPIKE, false)
    }

    private fun extractPdfUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }
    }

    companion object {
        const val ACTION_DEBUG_SPIKE = "com.genericdoc.app.DEBUG_SPIKE"
        const val EXTRA_OPEN_SPIKE = "open_spike"
    }
}

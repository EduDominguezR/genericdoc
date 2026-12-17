package com.genericdoc.app.ui.spike

import androidx.compose.runtime.Composable
import com.genericdoc.app.ui.scan.SpikeState

object DebugSpikeProvider {
    const val isSpikeEnabled: Boolean = false

    @Composable
    fun SpikeDestination(
        spike: SpikeState,
        availableLangs: List<String>,
        onRunSpike: () -> Unit,
        onBack: () -> Unit
    ) {
        // Not included in online release builds
    }
}

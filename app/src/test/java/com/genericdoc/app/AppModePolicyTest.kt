package com.genericdoc.app

import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.data.prefs.UserSettings
import com.genericdoc.app.ui.scan.AppModePolicy
import com.genericdoc.app.ui.scan.ScanUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppModePolicyTest {

    @Test
    fun `default UserSettings and ScanUiState start in OFFLINE mode`() {
        val settings = UserSettings()
        assertEquals(AppOperationMode.OFFLINE, settings.appMode)
        assertFalse(settings.onlineEnabled)
        assertFalse(settings.autoCheckUpdatesEnabled)

        val stateOnOnlineBuild = ScanUiState(
            onlineFlavorSupported = true,
            settings = settings
        )
        assertFalse(stateOnOnlineBuild.isOnlineModeEffective)
    }

    @Test
    fun `AppModePolicy requires both online build support and ONLINE mode`() {
        assertFalse(AppModePolicy.isEffectiveOnline(onlineFlavorSupported = false, mode = AppOperationMode.OFFLINE))
        assertFalse(AppModePolicy.isEffectiveOnline(onlineFlavorSupported = false, mode = AppOperationMode.ONLINE))
        assertFalse(AppModePolicy.isEffectiveOnline(onlineFlavorSupported = true, mode = AppOperationMode.OFFLINE))
        assertTrue(AppModePolicy.isEffectiveOnline(onlineFlavorSupported = true, mode = AppOperationMode.ONLINE))

        assertFalse(
            AppModePolicy.canUseRemoteEnhance(
                onlineFlavorSupported = true,
                mode = AppOperationMode.OFFLINE,
                onlineEnhanceEnabled = true
            )
        )
        assertFalse(
            AppModePolicy.canUseRemoteEnhance(
                onlineFlavorSupported = true,
                mode = AppOperationMode.ONLINE,
                onlineEnhanceEnabled = false
            )
        )
        assertTrue(
            AppModePolicy.canUseRemoteEnhance(
                onlineFlavorSupported = true,
                mode = AppOperationMode.ONLINE,
                onlineEnhanceEnabled = true
            )
        )

        assertFalse(AppModePolicy.canUseUpdateService(updateServiceSupported = true, mode = AppOperationMode.OFFLINE))
        assertFalse(AppModePolicy.canUseUpdateService(updateServiceSupported = false, mode = AppOperationMode.ONLINE))
        assertTrue(AppModePolicy.canUseUpdateService(updateServiceSupported = true, mode = AppOperationMode.ONLINE))
    }
}

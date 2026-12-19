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
        assertFalse(settings.appModeDialogShown)

        val state = ScanUiState(settings = settings)
        assertFalse(state.isOnlineModeEffective)
    }

    @Test
    fun `AppModePolicy depends strictly on AppOperationMode and feature toggles`() {
        assertFalse(AppModePolicy.isEffectiveOnline(AppOperationMode.OFFLINE))
        assertTrue(AppModePolicy.isEffectiveOnline(AppOperationMode.ONLINE))

        assertFalse(
            AppModePolicy.canUseRemoteEnhance(
                mode = AppOperationMode.OFFLINE,
                onlineEnhanceEnabled = true
            )
        )
        assertFalse(
            AppModePolicy.canUseRemoteEnhance(
                mode = AppOperationMode.ONLINE,
                onlineEnhanceEnabled = false
            )
        )
        assertTrue(
            AppModePolicy.canUseRemoteEnhance(
                mode = AppOperationMode.ONLINE,
                onlineEnhanceEnabled = true
            )
        )

        assertFalse(AppModePolicy.canUseUpdateService(AppOperationMode.OFFLINE))
        assertTrue(AppModePolicy.canUseUpdateService(AppOperationMode.ONLINE))
    }

    @Test
    fun `shouldShowFirstLaunchModeDialog shows once after tutorial completes`() {
        assertFalse(
            AppModePolicy.shouldShowFirstLaunchModeDialog(
                settingsLoaded = false,
                tutorialCompleted = true,
                appModeDialogShown = false
            )
        )
        assertFalse(
            AppModePolicy.shouldShowFirstLaunchModeDialog(
                settingsLoaded = true,
                tutorialCompleted = false,
                appModeDialogShown = false
            )
        )
        assertTrue(
            AppModePolicy.shouldShowFirstLaunchModeDialog(
                settingsLoaded = true,
                tutorialCompleted = true,
                appModeDialogShown = false
            )
        )
        assertFalse(
            AppModePolicy.shouldShowFirstLaunchModeDialog(
                settingsLoaded = true,
                tutorialCompleted = true,
                appModeDialogShown = true
            )
        )
    }
}

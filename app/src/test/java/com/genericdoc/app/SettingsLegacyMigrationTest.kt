package com.genericdoc.app

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.genericdoc.app.data.prefs.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLegacyMigrationTest {

    @Test
    fun `stripLegacyModeKeys removes all legacy keys and preserves unrelated preferences`() {
        val keepTheme = stringPreferencesKey("theme_mode")
        val keepOcr = booleanPreferencesKey("default_include_ocr")
        val prefs = mutablePreferencesOf(
            SettingsRepository.LEGACY_APP_MODE_KEY to "ONLINE",
            SettingsRepository.LEGACY_ONLINE_ENABLED_KEY to true,
            SettingsRepository.LEGACY_CUSTOM_ENHANCE_URL_KEY to "https://example.org",
            SettingsRepository.LEGACY_AUTO_CHECK_UPDATES_KEY to true,
            SettingsRepository.LEGACY_APP_MODE_DIALOG_SHOWN_KEY to true,
            SettingsRepository.LEGACY_LAST_UPDATE_CHECK_AT_KEY to 1_700_000_000L,
            keepTheme to "DARK",
            keepOcr to false
        )

        val removed = SettingsRepository.stripLegacyModeKeys(prefs)
        assertTrue(removed)
        assertFalse(prefs.contains(SettingsRepository.LEGACY_APP_MODE_KEY))
        assertFalse(prefs.contains(SettingsRepository.LEGACY_ONLINE_ENABLED_KEY))
        assertFalse(prefs.contains(SettingsRepository.LEGACY_CUSTOM_ENHANCE_URL_KEY))
        assertFalse(prefs.contains(SettingsRepository.LEGACY_AUTO_CHECK_UPDATES_KEY))
        assertFalse(prefs.contains(SettingsRepository.LEGACY_APP_MODE_DIALOG_SHOWN_KEY))
        assertFalse(prefs.contains(SettingsRepository.LEGACY_LAST_UPDATE_CHECK_AT_KEY))

        assertEquals("DARK", prefs[keepTheme])
        assertEquals(false, prefs[keepOcr])
    }

    @Test
    fun `stripLegacyModeKeys returns false when no legacy keys are present`() {
        val keepTheme = stringPreferencesKey("theme_mode")
        val prefs = mutablePreferencesOf(keepTheme to "LIGHT")

        val removed = SettingsRepository.stripLegacyModeKeys(prefs)
        assertFalse(removed)
        assertEquals("LIGHT", prefs[keepTheme])
    }
}

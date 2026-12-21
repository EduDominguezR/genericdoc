package com.genericdoc.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.PdfCompression
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "genericdoc_settings")

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultPageSize: PdfPageSize = PdfPageSize.A4,
    val defaultFormat: ExportFormat = ExportFormat.PDF,
    val defaultIncludeOcr: Boolean = true,
    val captureQuality: CaptureQuality = CaptureQuality.MP_12,
    val pdfCompression: PdfCompression = PdfCompression.BALANCED,
    val lastActualResolution: String = "",
    val tutorialCompleted: Boolean = false,
    val seenTipCamera: Boolean = false,
    val seenTipEdit: Boolean = false,
    val seenTipSave: Boolean = false,
    val genericDocStampEnabled: Boolean = true,
    val autoCaptureEnabled: Boolean = false,
    val autoAdjustEnabled: Boolean = true,
    val defaultFilterPreset: FilterPreset = FilterPreset.ENHANCED
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_PAGE_SIZE = stringPreferencesKey("default_page_size")
        val DEFAULT_FORMAT = stringPreferencesKey("default_format")
        val DEFAULT_INCLUDE_OCR = booleanPreferencesKey("default_include_ocr")
        val CAPTURE_QUALITY = stringPreferencesKey("capture_quality")
        val PDF_COMPRESSION = stringPreferencesKey("pdf_compression")
        val LAST_ACTUAL_RESOLUTION = stringPreferencesKey("last_actual_resolution")
        val TUTORIAL_COMPLETED = booleanPreferencesKey("tutorial_completed")
        val SEEN_TIP_CAMERA = booleanPreferencesKey("seen_tip_camera")
        val SEEN_TIP_EDIT = booleanPreferencesKey("seen_tip_edit")
        val SEEN_TIP_SAVE = booleanPreferencesKey("seen_tip_save")
        val GENERICDOC_STAMP_ENABLED = booleanPreferencesKey("genericdoc_stamp_enabled")
        val AUTO_CAPTURE_ENABLED = booleanPreferencesKey("auto_capture_enabled")
        val AUTO_ADJUST_ENABLED = booleanPreferencesKey("auto_adjust_enabled")
        val DEFAULT_FILTER_PRESET = stringPreferencesKey("default_filter_preset")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { name ->
                ThemeMode.entries.firstOrNull { it.name == name }
            } ?: ThemeMode.SYSTEM,
            defaultPageSize = prefs[Keys.DEFAULT_PAGE_SIZE]?.let { name ->
                PdfPageSize.entries.firstOrNull { it.name == name }
            } ?: PdfPageSize.A4,
            defaultFormat = prefs[Keys.DEFAULT_FORMAT]?.let { name ->
                ExportFormat.entries.firstOrNull { it.name == name }
            } ?: ExportFormat.PDF,
            defaultIncludeOcr = prefs[Keys.DEFAULT_INCLUDE_OCR] ?: true,
            captureQuality = prefs[Keys.CAPTURE_QUALITY]?.let { name ->
                CaptureQuality.entries.firstOrNull { it.name == name }
            } ?: CaptureQuality.MP_12,
            pdfCompression = prefs[Keys.PDF_COMPRESSION]?.let { name ->
                PdfCompression.entries.firstOrNull { it.name == name }
            } ?: PdfCompression.BALANCED,
            lastActualResolution = prefs[Keys.LAST_ACTUAL_RESOLUTION].orEmpty(),
            tutorialCompleted = prefs[Keys.TUTORIAL_COMPLETED] ?: false,
            seenTipCamera = prefs[Keys.SEEN_TIP_CAMERA] ?: false,
            seenTipEdit = prefs[Keys.SEEN_TIP_EDIT] ?: false,
            seenTipSave = prefs[Keys.SEEN_TIP_SAVE] ?: false,
            genericDocStampEnabled = prefs[Keys.GENERICDOC_STAMP_ENABLED] ?: true,
            autoCaptureEnabled = prefs[Keys.AUTO_CAPTURE_ENABLED] ?: false,
            autoAdjustEnabled = prefs[Keys.AUTO_ADJUST_ENABLED] ?: true,
            defaultFilterPreset = prefs[Keys.DEFAULT_FILTER_PRESET]?.let { FilterPreset.fromName(it) }
                ?: FilterPreset.ENHANCED
        )
    }

    suspend fun removeLegacyModeKeys() {
        runCatching {
            context.settingsDataStore.edit { prefs ->
                stripLegacyModeKeys(prefs)
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDefaultPageSize(size: PdfPageSize) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_PAGE_SIZE] = size.name }
    }

    suspend fun setDefaultFormat(format: ExportFormat) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_FORMAT] = format.name }
    }

    suspend fun setDefaultIncludeOcr(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_INCLUDE_OCR] = enabled }
    }

    suspend fun setCaptureQuality(quality: CaptureQuality) {
        context.settingsDataStore.edit { it[Keys.CAPTURE_QUALITY] = quality.name }
    }

    suspend fun setPdfCompression(compression: PdfCompression) {
        context.settingsDataStore.edit { it[Keys.PDF_COMPRESSION] = compression.name }
    }

    suspend fun setLastActualResolution(resolutionLabel: String) {
        context.settingsDataStore.edit { it[Keys.LAST_ACTUAL_RESOLUTION] = resolutionLabel }
    }

    suspend fun setTutorialCompleted(completed: Boolean) {
        context.settingsDataStore.edit { it[Keys.TUTORIAL_COMPLETED] = completed }
    }

    suspend fun markTipSeen(screen: String) {
        context.settingsDataStore.edit { prefs ->
            when (screen) {
                "camera" -> prefs[Keys.SEEN_TIP_CAMERA] = true
                "edit" -> prefs[Keys.SEEN_TIP_EDIT] = true
                "save" -> prefs[Keys.SEEN_TIP_SAVE] = true
            }
        }
    }

    suspend fun setGenericDocStampEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.GENERICDOC_STAMP_ENABLED] = enabled }
    }

    suspend fun setAutoCaptureEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CAPTURE_ENABLED] = enabled }
    }

    suspend fun setAutoAdjustEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_ADJUST_ENABLED] = enabled }
    }

    suspend fun setDefaultFilterPreset(preset: FilterPreset) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_FILTER_PRESET] = preset.name }
    }

    companion object {
        internal val LEGACY_APP_MODE_KEY = stringPreferencesKey("app_operation_mode")
        internal val LEGACY_ONLINE_ENABLED_KEY = booleanPreferencesKey("online_enabled")
        internal val LEGACY_CUSTOM_ENHANCE_URL_KEY = stringPreferencesKey("custom_enhance_url")
        internal val LEGACY_AUTO_CHECK_UPDATES_KEY = booleanPreferencesKey("auto_check_updates_enabled")
        internal val LEGACY_APP_MODE_DIALOG_SHOWN_KEY = booleanPreferencesKey("app_mode_dialog_shown")
        internal val LEGACY_LAST_UPDATE_CHECK_AT_KEY = longPreferencesKey("last_update_check_at")

        private val LEGACY_KEYS: List<Preferences.Key<*>> = listOf(
            LEGACY_APP_MODE_KEY,
            LEGACY_ONLINE_ENABLED_KEY,
            LEGACY_CUSTOM_ENHANCE_URL_KEY,
            LEGACY_AUTO_CHECK_UPDATES_KEY,
            LEGACY_APP_MODE_DIALOG_SHOWN_KEY,
            LEGACY_LAST_UPDATE_CHECK_AT_KEY
        )

        /**
         * Elimina de forma segura las claves antiguas de modos Online/Offline y comprobación automática
         * sin lanzar excepciones y sin tocar el resto de preferencias del usuario.
         */
        fun stripLegacyModeKeys(prefs: MutablePreferences): Boolean {
            var removedAny = false
            for (key in LEGACY_KEYS) {
                if (prefs.contains(key)) {
                    prefs.remove(key)
                    removedAny = true
                }
            }
            return removedAny
        }
    }
}

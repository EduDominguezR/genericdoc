package com.genericdoc.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.genericdoc.app.R
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.PdfCompression
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "genericdoc_settings")

enum class AppOperationMode(val labelRes: Int) {
    OFFLINE(R.string.app_mode_offline),
    ONLINE(R.string.app_mode_online)
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultPageSize: PdfPageSize = PdfPageSize.A4,
    val defaultFormat: ExportFormat = ExportFormat.PDF,
    val defaultIncludeOcr: Boolean = true,
    val captureQuality: CaptureQuality = CaptureQuality.MP_12,
    val pdfCompression: PdfCompression = PdfCompression.BALANCED,
    val lastActualResolution: String = "",
    val appMode: AppOperationMode = AppOperationMode.OFFLINE,
    val onlineEnabled: Boolean = false,
    val customEnhanceUrl: String = "",
    val tutorialCompleted: Boolean = false,
    val seenTipCamera: Boolean = false,
    val seenTipEdit: Boolean = false,
    val seenTipSave: Boolean = false,
    val genericDocStampEnabled: Boolean = true,
    val autoCaptureEnabled: Boolean = false,
    val autoCheckUpdatesEnabled: Boolean = false,
    val appModeDialogShown: Boolean = false,
    val lastUpdateCheckAt: Long = 0L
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
        val APP_MODE = stringPreferencesKey("app_operation_mode")
        val ONLINE_ENABLED = booleanPreferencesKey("online_enabled")
        val CUSTOM_ENHANCE_URL = stringPreferencesKey("custom_enhance_url")
        val TUTORIAL_COMPLETED = booleanPreferencesKey("tutorial_completed")
        val SEEN_TIP_CAMERA = booleanPreferencesKey("seen_tip_camera")
        val SEEN_TIP_EDIT = booleanPreferencesKey("seen_tip_edit")
        val SEEN_TIP_SAVE = booleanPreferencesKey("seen_tip_save")
        val GENERICDOC_STAMP_ENABLED = booleanPreferencesKey("genericdoc_stamp_enabled")
        val AUTO_CAPTURE_ENABLED = booleanPreferencesKey("auto_capture_enabled")
        val AUTO_CHECK_UPDATES_ENABLED = booleanPreferencesKey("auto_check_updates_enabled")
        val APP_MODE_DIALOG_SHOWN = booleanPreferencesKey("app_mode_dialog_shown")
        val LAST_UPDATE_CHECK_AT = longPreferencesKey("last_update_check_at")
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
            appMode = prefs[Keys.APP_MODE]?.let { name ->
                AppOperationMode.entries.firstOrNull { it.name == name }
            } ?: AppOperationMode.OFFLINE,
            onlineEnabled = prefs[Keys.ONLINE_ENABLED] ?: false,
            customEnhanceUrl = prefs[Keys.CUSTOM_ENHANCE_URL].orEmpty(),
            tutorialCompleted = prefs[Keys.TUTORIAL_COMPLETED] ?: false,
            seenTipCamera = prefs[Keys.SEEN_TIP_CAMERA] ?: false,
            seenTipEdit = prefs[Keys.SEEN_TIP_EDIT] ?: false,
            seenTipSave = prefs[Keys.SEEN_TIP_SAVE] ?: false,
            genericDocStampEnabled = prefs[Keys.GENERICDOC_STAMP_ENABLED] ?: true,
            autoCaptureEnabled = prefs[Keys.AUTO_CAPTURE_ENABLED] ?: false,
            autoCheckUpdatesEnabled = prefs[Keys.AUTO_CHECK_UPDATES_ENABLED] ?: false,
            appModeDialogShown = prefs[Keys.APP_MODE_DIALOG_SHOWN] ?: false,
            lastUpdateCheckAt = prefs[Keys.LAST_UPDATE_CHECK_AT] ?: 0L
        )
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

    suspend fun setAppMode(mode: AppOperationMode) {
        context.settingsDataStore.edit { it[Keys.APP_MODE] = mode.name }
    }

    suspend fun setOnlineEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ONLINE_ENABLED] = enabled }
    }

    suspend fun setCustomEnhanceUrl(url: String) {
        context.settingsDataStore.edit { it[Keys.CUSTOM_ENHANCE_URL] = url.trim() }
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

    suspend fun setAutoCheckUpdatesEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CHECK_UPDATES_ENABLED] = enabled }
    }

    suspend fun setAppModeDialogShown(shown: Boolean) {
        context.settingsDataStore.edit { it[Keys.APP_MODE_DIALOG_SHOWN] = shown }
    }

    suspend fun setLastUpdateCheckAt(timestampMs: Long) {
        context.settingsDataStore.edit { it[Keys.LAST_UPDATE_CHECK_AT] = timestampMs }
    }
}

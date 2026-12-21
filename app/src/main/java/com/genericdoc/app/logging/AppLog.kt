package com.genericdoc.app.logging

import android.content.Context
import android.os.Build
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppLogLevel {
    INFO,
    WARN,
    ERROR,
    FATAL
}

data class AppLogEnvironment(
    val versionName: String,
    val versionCode: Int,
    val deviceModel: String,
    val androidVersion: String,
    val abi: String
)

/**
 * Registro rotativo local de errores (solo en filesDir/logs/).
 * Nunca envía datos a Internet y sanea rutas, URIs y nombres de archivo de usuario.
 */
object AppLog {
    const val LOGS_SUBDIR = "logs"
    const val LOG_FILE_NAME = "app_log.txt"
    const val MAX_FILE_BYTES = 200 * 1024
    const val MAX_EVENTS = 30
    const val MAX_STACK_TRACE_CHARS = 4_000
    const val MAX_MESSAGE_CHARS = 500
    private const val EVENT_DELIMITER = "===EVENT===\n"

    private val lock = Any()

    @Volatile
    private var appFilesDir: File? = null

    @Volatile
    private var environment: AppLogEnvironment = AppLogEnvironment(
        versionName = "unknown",
        versionCode = 0,
        deviceModel = "unknown",
        androidVersion = "unknown",
        abi = "unknown"
    )

    fun init(context: Context) {
        val appContext = context.applicationContext
        appFilesDir = appContext.filesDir
        val model = listOfNotNull(
            Build.MANUFACTURER?.takeIf { it.isNotBlank() },
            Build.MODEL?.takeIf { it.isNotBlank() }
        ).joinToString(" ").ifBlank { "Android" }
        val abi = Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "unknown"
        environment = AppLogEnvironment(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            deviceModel = model,
            androidVersion = "Android ${Build.VERSION.RELEASE ?: "?"} (SDK ${Build.VERSION.SDK_INT})",
            abi = abi
        )
        runCatching { logsDir(appContext.filesDir).mkdirs() }
    }

    fun logsDir(filesDir: File): File = File(filesDir, LOGS_SUBDIR)

    fun logFile(filesDir: File): File = File(logsDir(filesDir), LOG_FILE_NAME)

    fun info(category: String, message: String) {
        log(AppLogLevel.INFO, category, message, null)
    }

    fun warn(category: String, message: String, throwable: Throwable? = null) {
        log(AppLogLevel.WARN, category, message, throwable)
    }

    fun error(category: String, message: String, throwable: Throwable? = null) {
        log(AppLogLevel.ERROR, category, message, throwable)
    }

    fun fatal(category: String, message: String, throwable: Throwable) {
        log(AppLogLevel.FATAL, category, message, throwable)
    }

    private fun log(level: AppLogLevel, category: String, message: String, throwable: Throwable?) {
        val dir = appFilesDir ?: return
        runCatching {
            appendEvent(
                filesDir = dir,
                level = level,
                category = category,
                message = message,
                throwable = throwable,
                env = environment
            )
        }
    }

    fun appendEvent(
        filesDir: File,
        level: AppLogLevel,
        category: String,
        message: String,
        throwable: Throwable? = null,
        env: AppLogEnvironment = environment,
        timestampMs: Long = System.currentTimeMillis(),
        maxFileBytes: Int = MAX_FILE_BYTES,
        maxEvents: Int = MAX_EVENTS
    ) {
        synchronized(lock) {
            val dir = logsDir(filesDir)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, LOG_FILE_NAME)

            val formattedEvent = formatEvent(
                level = level,
                category = category,
                message = message,
                throwable = throwable,
                env = env,
                timestampMs = timestampMs
            )

            val existingEvents = if (file.exists() && file.isFile) {
                parseEvents(file.readText(Charsets.UTF_8))
            } else {
                emptyList()
            }

            val updated = trimEvents(
                events = existingEvents + formattedEvent,
                maxEvents = maxEvents,
                maxFileBytes = maxFileBytes
            )
            val payload = updated.joinToString(separator = "")
            val tmp = File(dir, "$LOG_FILE_NAME.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun readReport(filesDir: File? = appFilesDir): String {
        val dir = filesDir ?: return ""
        synchronized(lock) {
            val file = logFile(dir)
            if (!file.exists() || !file.isFile) return ""
            return runCatching { file.readText(Charsets.UTF_8).trim() }.getOrDefault("")
        }
    }

    fun hasLogs(filesDir: File? = appFilesDir): Boolean {
        val dir = filesDir ?: return false
        val file = logFile(dir)
        return file.exists() && file.length() > 0L
    }

    fun clearLogs(filesDir: File? = appFilesDir) {
        val dir = filesDir ?: return
        synchronized(lock) {
            val file = logFile(dir)
            if (file.exists()) runCatching { file.delete() }
            val tmp = File(logsDir(dir), "$LOG_FILE_NAME.tmp")
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    fun formatEvent(
        level: AppLogLevel,
        category: String,
        message: String,
        throwable: Throwable? = null,
        env: AppLogEnvironment = environment,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timestampMs))
        val safeCategory = category.trim().ifBlank { "app" }.take(40)
        val safeMessage = sanitize(message).take(MAX_MESSAGE_CHARS)
        val sb = StringBuilder()
        sb.append(EVENT_DELIMITER)
        sb.append("[$timestamp] [${level.name}] [$safeCategory]\n")
        sb.append("App: ${env.versionName} (${env.versionCode}) | Device: ${env.deviceModel} | OS: ${env.androidVersion} | ABI: ${env.abi}\n")
        if (safeMessage.isNotBlank()) {
            sb.append("Message: $safeMessage\n")
        }
        if (throwable != null) {
            val rawTrace = throwable.stackTraceToString()
            val cleanTrace = sanitize(rawTrace)
            val truncatedTrace = if (cleanTrace.length > MAX_STACK_TRACE_CHARS) {
                cleanTrace.take(MAX_STACK_TRACE_CHARS) + "\n... [stack trace truncado]"
            } else {
                cleanTrace
            }
            sb.append(truncatedTrace.trimEnd()).append('\n')
        }
        sb.append('\n')
        return sb.toString()
    }

    fun formatTechnicalDetail(throwable: Throwable): String {
        val msg = sanitize(throwable.message.orEmpty()).take(400)
        val trace = sanitize(throwable.stackTraceToString()).take(1_600)
        return buildString {
            append(throwable.javaClass.name)
            if (msg.isNotBlank()) append(": ").append(msg)
            if (trace.isNotBlank()) {
                append("\n")
                append(trace)
            }
        }
    }

    fun friendlyMessage(context: Context, throwable: Throwable): String {
        val msg = throwable.message.orEmpty()
        return when {
            throwable is IllegalArgumentException &&
                (msg.contains("configured root", ignoreCase = true) ||
                    msg.contains("FileProvider", ignoreCase = true)) ->
                context.getString(R.string.error_friendly_open_file)
            throwable is SecurityException -> context.getString(R.string.error_friendly_permission)
            throwable is FileNotFoundException -> context.getString(R.string.error_friendly_file_not_found)
            throwable is OutOfMemoryError -> context.getString(R.string.error_friendly_out_of_memory)
            throwable is IOException -> context.getString(R.string.error_friendly_io)
            else -> context.getString(R.string.error_friendly_generic)
        }
    }

    /**
     * Reemplaza URIs, rutas de archivos y nombres de documentos de usuario por marcadores
     * genéricos (<file>, <doc>) para no filtrar datos personales en registros locales.
     */
    fun sanitize(raw: String): String {
        if (raw.isEmpty()) return ""
        var text = raw
        text = CONTENT_OR_FILE_URI_REGEX.replace(text, "<file>")
        text = LABELED_TITLE_REGEX.replace(text) { match ->
            "${match.groupValues[1]}=<doc>"
        }
        text = ABS_PATH_REGEX.replace(text, "<file>")
        text = FILE_NAME_REGEX.replace(text, "<file>")
        return text
    }

    internal fun parseEvents(content: String): List<String> {
        if (content.isBlank()) return emptyList()
        return content.split(EVENT_DELIMITER)
            .filter { it.isNotBlank() }
            .map { EVENT_DELIMITER + it }
    }

    internal fun trimEvents(
        events: List<String>,
        maxEvents: Int = MAX_EVENTS,
        maxFileBytes: Int = MAX_FILE_BYTES
    ): List<String> {
        if (events.isEmpty() || maxEvents <= 0 || maxFileBytes <= 0) return emptyList()
        val kept = ArrayDeque<String>()
        var totalBytes = 0
        for (i in events.lastIndex downTo 0) {
            if (kept.size >= maxEvents) break
            var candidate = events[i]
            var bytes = candidate.toByteArray(Charsets.UTF_8).size
            if (bytes > maxFileBytes) {
                candidate = truncateToMaxUtf8Bytes(candidate, maxFileBytes)
                bytes = candidate.toByteArray(Charsets.UTF_8).size
            }
            if (totalBytes + bytes > maxFileBytes && kept.isNotEmpty()) break
            kept.addFirst(candidate)
            totalBytes += bytes
        }
        return kept.toList()
    }

    private fun truncateToMaxUtf8Bytes(text: String, maxBytes: Int): String {
        val marker = "\n... [truncado]\n"
        val markerBytes = marker.toByteArray(Charsets.UTF_8).size
        val targetBytes = (maxBytes - markerBytes).coerceAtLeast(0)
        val raw = text.toByteArray(Charsets.UTF_8)
        if (raw.size <= maxBytes) return text
        var end = targetBytes.coerceAtMost(raw.size)
        // Evitar cortar en medio de una secuencia UTF-8 multibyte.
        while (end > 0 && (raw[end].toInt() and 0xC0) == 0x80) {
            end--
        }
        return String(raw, 0, end, Charsets.UTF_8) + marker
    }

    private val CONTENT_OR_FILE_URI_REGEX = Regex("""(?:content|file)://[^\s'"()]+""", RegexOption.IGNORE_CASE)
    private val LABELED_TITLE_REGEX = Regex("""\b(title|titulo|título|doc|document|documento)\s*=\s*(?:"[^"]*"|'[^']*'|\S+)""", RegexOption.IGNORE_CASE)
    private val ABS_PATH_REGEX = Regex("""/(?:data|storage|sdcard|cache|files|mnt|emulated|proc|system|vendor)/[^\s:'"(),;]+""", RegexOption.IGNORE_CASE)
    private val FILE_NAME_REGEX = Regex("""\b[\p{L}\p{N}_\- ]{1,80}\.(?:pdf|jpe?g|png|webp|docx|pptx|xlsx|txt|zip)\b""", RegexOption.IGNORE_CASE)
}

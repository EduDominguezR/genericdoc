package com.genericdoc.app.crash

import android.content.Context
import android.util.Log
import com.genericdoc.app.logging.AppLog
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashHandler : Thread.UncaughtExceptionHandler {
    private const val TAG = "GenericDocCrash"
    private const val CRASH_LOG_FILE = "crash.log"

    @Volatile
    private var appFilesDir: File? = null
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    fun install(context: Context) {
        val dir = context.applicationContext.filesDir
        appFilesDir = dir
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current !== this) {
            previousHandler = current
            Thread.setDefaultUncaughtExceptionHandler(this)
        }
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            val dir = appFilesDir
            if (dir != null) {
                writeCrashReport(dir, thread.name, throwable)
            }
            AppLog.fatal("crash", "Excepción no controlada en hilo ${thread.name}", throwable)
            Log.e(TAG, "Error fatal capturado en hilo ${thread.name}", throwable)
        } catch (_: Throwable) {
            // Avoid recursive exception inside handler
        } finally {
            val prev = previousHandler
            if (prev != null) {
                prev.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    fun writeCrashReport(filesDir: File, threadName: String, throwable: Throwable) {
        if (!filesDir.exists()) filesDir.mkdirs()
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val trace = throwable.stackTraceToString()
        val report = buildString {
            appendLine("GenericDoc Crash Report (solo almacenamiento local)")
            appendLine("Fecha: $timestamp")
            appendLine("Hilo: $threadName")
            appendLine("Error: ${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
            appendLine()
            append(trace)
        }
        File(filesDir, CRASH_LOG_FILE).writeText(report)
    }

    fun readPendingCrashLog(filesDir: File): String? {
        val file = File(filesDir, CRASH_LOG_FILE)
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun clearCrashLog(filesDir: File) {
        runCatching {
            val file = File(filesDir, CRASH_LOG_FILE)
            if (file.exists()) file.delete()
        }
    }
}

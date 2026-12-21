package com.genericdoc.app

import android.app.Application
import com.genericdoc.app.crash.CrashHandler
import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.online.ApkUpdateVerifier
import com.genericdoc.app.pdftools.PdfToolsViewModel
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class GenericDocApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        CrashHandler.install(this)
        runCatching {
            ApkUpdateVerifier.cleanupStaleUpdateApks(cacheDir)
        }
        runCatching {
            PdfToolsViewModel.cleanupInputCache(cacheDir)
        }
        runCatching {
            PDFBoxResourceLoader.init(applicationContext)
        }
    }
}

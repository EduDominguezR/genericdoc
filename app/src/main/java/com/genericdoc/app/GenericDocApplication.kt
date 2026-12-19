package com.genericdoc.app

import android.app.Application
import com.genericdoc.app.crash.CrashHandler
import com.genericdoc.app.online.ApkUpdateVerifier
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class GenericDocApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashHandler.install(this)
        runCatching {
            ApkUpdateVerifier.cleanupStaleUpdateApks(cacheDir)
        }
        runCatching {
            PDFBoxResourceLoader.init(applicationContext)
        }
    }
}

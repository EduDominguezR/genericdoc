package com.genericdoc.app

import android.app.Application
import com.genericdoc.app.crash.CrashHandler
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class GenericDocApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashHandler.install(this)
        runCatching {
            PDFBoxResourceLoader.init(applicationContext)
        }
    }
}

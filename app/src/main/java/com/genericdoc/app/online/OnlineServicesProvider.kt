package com.genericdoc.app.online

import android.content.Context

object OnlineServicesProvider {
    fun createUpdateService(context: Context): UpdateService =
        GitHubUpdateService(context = context.applicationContext)
}

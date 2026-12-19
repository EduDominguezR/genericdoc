package com.genericdoc.app.online

import android.content.Context

object OnlineServicesProvider {
    fun create(context: Context): OnlineServices =
        HttpOnlineServices(context = context.applicationContext)

    fun createUpdateService(context: Context): UpdateService =
        GitHubUpdateService(context = context.applicationContext)
}

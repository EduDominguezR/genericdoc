package com.genericdoc.app.online

import android.content.Context

object OnlineServicesProvider {
    fun create(context: Context): OnlineServices = OfflineOnlineServices(context.applicationContext)

    fun createUpdateService(context: Context): UpdateService = OfflineUpdateService()
}

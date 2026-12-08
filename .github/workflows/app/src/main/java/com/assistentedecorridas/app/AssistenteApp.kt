package com.assistentedecorridas.app

import android.app.Application
import com.assistentedecorridas.app.service.MonitorCoordinator

class AssistenteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MonitorCoordinator.initialize(this)
    }
}

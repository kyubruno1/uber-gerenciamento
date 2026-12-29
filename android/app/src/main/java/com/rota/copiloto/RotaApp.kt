package com.rota.copiloto

import android.app.Application
import com.rota.copiloto.data.RideRepository
import com.rota.copiloto.service.RideNotificationManager

class RotaApp : Application() {

    lateinit var repository: RideRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = RideRepository(this)
        RideNotificationManager.ensureChannel(this)
    }
}

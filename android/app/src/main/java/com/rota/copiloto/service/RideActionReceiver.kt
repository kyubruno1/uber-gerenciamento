package com.rota.copiloto.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.rota.copiloto.RotaApp

class RideActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val rideId = intent.getStringExtra(RideNotificationManager.EXTRA_RIDE_ID) ?: return
        val repo = (context.applicationContext as? RotaApp)?.repository ?: return

        when (intent.action) {
            RideNotificationManager.ACTION_CONFIRM -> {
                repo.confirmRide(rideId)
                RideNotificationManager.cancel(context, rideId)
            }
            RideNotificationManager.ACTION_DISCARD -> {
                repo.discardRide(rideId)
                RideNotificationManager.cancel(context, rideId)
            }
        }
    }
}

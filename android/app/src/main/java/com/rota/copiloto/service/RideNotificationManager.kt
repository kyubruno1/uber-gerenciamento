package com.rota.copiloto.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.rota.copiloto.R
import com.rota.copiloto.core.RecordedRide
import com.rota.copiloto.ui.MainActivity
import java.util.Locale

object RideNotificationManager {

    const val CHANNEL_ID = "rota_auto_rides"
    const val EXTRA_RIDE_ID = "extra_ride_id"
    const val ACTION_CONFIRM = "com.rota.copiloto.ACTION_CONFIRM"
    const val ACTION_DISCARD = "com.rota.copiloto.ACTION_DISCARD"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Corridas registradas",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifica quando uma corrida aceita é registrada automaticamente e permite ajustar ou confirmar."
        }
        manager.createNotificationChannel(channel)
    }

    fun showRideNotification(context: Context, ride: RecordedRide, completed: Boolean) {
        ensureChannel(context)
        val notifId = ride.id.hashCode()

        val editIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_RIDE_ID, ride.id)
        }
        val editPending = PendingIntent.getActivity(
            context,
            notifId,
            editIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val confirmIntent = Intent(context, RideActionReceiver::class.java).apply {
            action = ACTION_CONFIRM
            putExtra(EXTRA_RIDE_ID, ride.id)
        }
        val confirmPending = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            confirmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val discardIntent = Intent(context, RideActionReceiver::class.java).apply {
            action = ACTION_DISCARD
            putExtra(EXTRA_RIDE_ID, ride.id)
        }
        val discardPending = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            discardIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val ptBr = Locale("pt", "BR")
        val title = if (completed) {
            "Corrida finalizada · toque para ajustar"
        } else {
            "Corrida registrada · ${ride.category}"
        }
        val text = "Bruto R$ %.2f · Líq. est. R$ %.2f · %.1f km".format(
            ptBr,
            ride.grossTotal,
            ride.netProfit,
            ride.totalKm
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_rota)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$text\nConfirme se o valor final bateu ou toque em Ajustar para incluir gorjeta/pedágio."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(editPending)
            .addAction(0, "Confirmar", confirmPending)
            .addAction(0, "Ajustar", editPending)
            .addAction(0, "Descartar", discardPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    fun cancel(context: Context, rideId: String) {
        NotificationManagerCompat.from(context).cancel(rideId.hashCode())
    }
}

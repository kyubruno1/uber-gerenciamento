package com.rota.copiloto.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.rota.copiloto.R
import com.rota.copiloto.core.AreaMatchKind
import com.rota.copiloto.core.RecordedRide
import com.rota.copiloto.core.RideEvaluation
import com.rota.copiloto.core.RideOffer
import com.rota.copiloto.ui.MainActivity
import java.util.Locale

object RideNotificationManager {

    const val CHANNEL_ID = "rota_auto_rides_silent"
    const val OFFER_CHANNEL_ID = "rota_offer_alerts_silent"
    private const val LEGACY_CHANNEL_ID = "rota_auto_rides"
    private const val LEGACY_OFFER_CHANNEL_ID = "rota_offer_alerts"
    const val OFFER_NOTIFICATION_ID = 99100
    const val EXTRA_RIDE_ID = "extra_ride_id"
    const val ACTION_CONFIRM = "com.rota.copiloto.ACTION_CONFIRM"
    const val ACTION_DISCARD = "com.rota.copiloto.ACTION_DISCARD"

    private val ptBr = Locale("pt", "BR")

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Remove canais antigos de alta prioridade para evitar pop-up na frente do card.
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        runCatching { manager.deleteNotificationChannel(LEGACY_OFFER_CHANNEL_ID) }

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Corridas registradas (silencioso)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Fica apenas no menu de notificações com atalhos para mapas, confirmar ou ajustar."
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                OFFER_CHANNEL_ID,
                "Ofertas (só na gaveta)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Fica apenas no menu de notificações (sem aparecer na frente do card) com botões para mapa do embarque e desembarque."
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
        )
    }

    /**
     * Notificação rápida quando uma oferta toca:
     * exibe R$/km, R$/h, lucro líquido, nota do passageiro e atalhos para os mapas.
     */
    fun showOfferNotification(context: Context, offer: RideOffer, eval: RideEvaluation) {
        ensureChannel(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            context,
            OFFER_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val ratingPart = offer.passengerRating?.let { " · ★ %.2f".format(ptBr, it) } ?: ""
        val areaPrefix = when (eval.areaMatch.kind) {
            AreaMatchKind.AVOID -> "⚠ EVITAR · "
            AreaMatchKind.HOME -> "🏠 CASA · "
            AreaMatchKind.NONE -> ""
        }
        val title = "$areaPrefix${eval.rating.label.uppercase(ptBr)} · Líq. R$ %.2f · %s%s".format(
            ptBr,
            eval.netProfit,
            offer.category,
            ratingPart
        )
        val summary = buildString {
            append(eval.grossPerKm?.let { "R$ %.2f/km".format(ptBr, it) } ?: "—/km")
            append(" · ")
            append(eval.netPerHour?.let { "R$ %.0f/h".format(ptBr, it) } ?: "—/h")
            append(" · %.1f km · %.0f min".format(ptBr, offer.totalKm, offer.totalMinutes))
        }
        val bigText = buildString {
            append(summary)
            if (offer.pickupAddress.isNotBlank()) append("\n📍 Embarque: ${offer.pickupAddress}")
            if (offer.destinationAddress.isNotBlank()) append("\n🏁 Desembarque: ${offer.destinationAddress}")
        }

        val builder = NotificationCompat.Builder(context, OFFER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_rota)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(25_000L)
            .setContentIntent(openAppPending)

        if (offer.pickupAddress.isNotBlank()) {
            val pickupPending = mapPendingIntent(context, OFFER_NOTIFICATION_ID + 1, offer.pickupAddress)
            builder.addAction(0, "Mapa embarque", pickupPending)
        }
        if (offer.destinationAddress.isNotBlank()) {
            val destPending = mapPendingIntent(context, OFFER_NOTIFICATION_ID + 2, offer.destinationAddress)
            builder.addAction(0, "Mapa destino", destPending)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(OFFER_NOTIFICATION_ID, builder.build())
        }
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

        val ratingPart = ride.passengerRating?.let { " · ★ %.2f".format(ptBr, it) } ?: ""
        val title = if (completed) {
            "Corrida finalizada · toque para ajustar"
        } else {
            "Corrida registrada · ${ride.category}$ratingPart"
        }
        val text = "Bruto R$ %.2f · Líq. est. R$ %.2f · %.1f km".format(
            ptBr,
            ride.grossTotal,
            ride.netProfit,
            ride.totalKm
        )
        val bigText = buildString {
            append(text)
            if (ride.pickupAddress.isNotBlank()) append("\n📍 Embarque: ${ride.pickupAddress}")
            if (ride.destinationAddress.isNotBlank()) append("\n🏁 Desembarque: ${ride.destinationAddress}")
            if (completed) {
                append("\nConfirme se o valor bateu ou toque em Ajustar para incluir gorjeta/pedágio.")
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_rota)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(editPending)

        if (!completed && (ride.pickupAddress.isNotBlank() || ride.destinationAddress.isNotBlank())) {
            // Na corrida aceita, prioriza atalhos de mapa + Ajustar.
            if (ride.pickupAddress.isNotBlank()) {
                builder.addAction(0, "Embarque", mapPendingIntent(context, notifId + 10, ride.pickupAddress))
            }
            if (ride.destinationAddress.isNotBlank()) {
                builder.addAction(0, "Desembarque", mapPendingIntent(context, notifId + 11, ride.destinationAddress))
            }
            builder.addAction(0, "Ajustar", editPending)
        } else {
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
            builder.addAction(0, "Confirmar", confirmPending)
            builder.addAction(0, "Ajustar", editPending)
            builder.addAction(0, "Descartar", discardPending)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun cancel(context: Context, rideId: String) {
        NotificationManagerCompat.from(context).cancel(rideId.hashCode())
    }

    private fun mapPendingIntent(context: Context, requestCode: Int, address: String): PendingIntent {
        val intent = MapIntents.buildMapsIntent(context, address)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

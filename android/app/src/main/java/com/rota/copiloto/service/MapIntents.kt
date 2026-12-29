package com.rota.copiloto.service

import android.content.Context
import android.content.Intent
import android.net.Uri

object MapIntents {

    fun buildMapsIntent(context: Context, address: String): Intent {
        val clean = address.trim()
        val encoded = Uri.encode(clean)
        val geoUri = Uri.parse("geo:0,0?q=$encoded")
        val mapsIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (mapsIntent.resolveActivity(context.packageManager) != null) {
            mapsIntent
        } else {
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openAddress(context: Context, address: String) {
        if (address.isBlank()) return
        runCatching {
            context.startActivity(buildMapsIntent(context, address))
        }
    }
}

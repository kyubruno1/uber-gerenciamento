package com.rota.copiloto.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.rota.copiloto.RotaApp
import com.rota.copiloto.service.RideNotificationManager

class MainActivity : ComponentActivity() {

    private val pendingRideId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        val repo = (application as RotaApp).repository
        setContent {
            RotaTheme {
                RotaCopilotoRoot(
                    repo = repo,
                    openRideId = pendingRideId.value,
                    onRideDialogClosed = { pendingRideId.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(RideNotificationManager.EXTRA_RIDE_ID)?.let {
            pendingRideId.value = it
        }
        val uri = intent.data
        if (uri != null && uri.scheme == "rota" && uri.host == "auth") {
            (application as RotaApp).repository.handleAuthDeepLink(uri)
        }
    }
}

package com.rota.copiloto.data

import android.content.Context
import com.rota.copiloto.core.PricingSettings

data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val expiresAtMs: Long
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("rota_copiloto_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): PricingSettings = PricingSettings(
        vehicleName = prefs.getString("vehicle_name", "Meu carro") ?: "Meu carro",
        fuelMethod = prefs.getString("fuel_method", "estimate") ?: "estimate",
        consumptionKmPerL = prefs.getFloat("consumption_km_l", 10.0f).toDouble(),
        fuelPricePerL = prefs.getFloat("fuel_price_l", 5.80f).toDouble(),
        maintenancePerKm = prefs.getFloat("maintenance_km", 0.18f).toDouble(),
        tiresPerKm = prefs.getFloat("tires_km", 0.08f).toDouble(),
        extraCostPerKm = prefs.getFloat("extra_km", 0.0f).toDouble(),
        greenMinPerKm = prefs.getFloat("green_min_km", 2.00f).toDouble(),
        yellowMinPerKm = prefs.getFloat("yellow_min_km", 1.40f).toDouble(),
        greenMinPerHour = prefs.getFloat("green_min_h", 45.0f).toDouble(),
        yellowMinPerHour = prefs.getFloat("yellow_min_h", 30.0f).toDouble(),
        greenMinNetProfit = prefs.getFloat("green_min_net", 8.0f).toDouble(),
        overlayDurationSeconds = prefs.getInt("overlay_duration_s", 15),
        overlayFontScale = prefs.getFloat("overlay_font_scale", 1.0f),
        overlayOpacity = prefs.getFloat("overlay_opacity", 0.94f),
        overlayWidthPercent = prefs.getInt("overlay_width_pct", 94),
        overlayCompactMode = prefs.getBoolean("overlay_compact", false),
        overlayShowPassengerRating = prefs.getBoolean("overlay_show_rating", true),
        overlayShowMapButtons = prefs.getBoolean("overlay_show_maps", true),
        offerNotificationsEnabled = prefs.getBoolean("offer_notifs_enabled", true),
        passengerGreenMinRating = prefs.getFloat("pass_green_min", 4.85f).toDouble(),
        passengerYellowMinRating = prefs.getFloat("pass_yellow_min", 4.70f).toDouble(),
        overlayEnabled = prefs.getBoolean("overlay_enabled", true),
        autoRecordEnabled = prefs.getBoolean("auto_record_enabled", true),
        diagnosticCaptureEnabled = prefs.getBoolean("diagnostic_capture", false)
    )

    fun saveSettings(s: PricingSettings) {
        prefs.edit()
            .putString("vehicle_name", s.vehicleName)
            .putString("fuel_method", s.fuelMethod)
            .putFloat("consumption_km_l", s.consumptionKmPerL.toFloat())
            .putFloat("fuel_price_l", s.fuelPricePerL.toFloat())
            .putFloat("maintenance_km", s.maintenancePerKm.toFloat())
            .putFloat("tires_km", s.tiresPerKm.toFloat())
            .putFloat("extra_km", s.extraCostPerKm.toFloat())
            .putFloat("green_min_km", s.greenMinPerKm.toFloat())
            .putFloat("yellow_min_km", s.yellowMinPerKm.toFloat())
            .putFloat("green_min_h", s.greenMinPerHour.toFloat())
            .putFloat("yellow_min_h", s.yellowMinPerHour.toFloat())
            .putFloat("green_min_net", s.greenMinNetProfit.toFloat())
            .putInt("overlay_duration_s", s.overlayDurationSeconds)
            .putFloat("overlay_font_scale", s.overlayFontScale)
            .putFloat("overlay_opacity", s.overlayOpacity)
            .putInt("overlay_width_pct", s.overlayWidthPercent)
            .putBoolean("overlay_compact", s.overlayCompactMode)
            .putBoolean("overlay_show_rating", s.overlayShowPassengerRating)
            .putBoolean("overlay_show_maps", s.overlayShowMapButtons)
            .putBoolean("offer_notifs_enabled", s.offerNotificationsEnabled)
            .putFloat("pass_green_min", s.passengerGreenMinRating.toFloat())
            .putFloat("pass_yellow_min", s.passengerYellowMinRating.toFloat())
            .putBoolean("overlay_enabled", s.overlayEnabled)
            .putBoolean("auto_record_enabled", s.autoRecordEnabled)
            .putBoolean("diagnostic_capture", s.diagnosticCaptureEnabled)
            .apply()
    }

    fun loadSession(): AuthSession? {
        val access = prefs.getString("auth_access", null) ?: return null
        val refresh = prefs.getString("auth_refresh", null) ?: return null
        val userId = prefs.getString("auth_user_id", null) ?: return null
        val email = prefs.getString("auth_email", "") ?: ""
        val expiresAt = prefs.getLong("auth_expires_at", 0L)
        return AuthSession(access, refresh, userId, email, expiresAt)
    }

    fun saveSession(session: AuthSession) {
        prefs.edit()
            .putString("auth_access", session.accessToken)
            .putString("auth_refresh", session.refreshToken)
            .putString("auth_user_id", session.userId)
            .putString("auth_email", session.email)
            .putLong("auth_expires_at", session.expiresAtMs)
            .apply()
    }

    fun clearSession() {
        prefs.edit()
            .remove("auth_access")
            .remove("auth_refresh")
            .remove("auth_user_id")
            .remove("auth_email")
            .remove("auth_expires_at")
            .apply()
    }

    fun getLastOtpRequestMs(): Long = prefs.getLong("last_otp_ms", 0L)
    fun setLastOtpRequestMs(ms: Long) {
        prefs.edit().putLong("last_otp_ms", ms).apply()
    }

    fun getLastSyncMs(): Long = prefs.getLong("last_sync_ms", 0L)
    fun setLastSyncMs(ms: Long) {
        prefs.edit().putLong("last_sync_ms", ms).apply()
    }
}

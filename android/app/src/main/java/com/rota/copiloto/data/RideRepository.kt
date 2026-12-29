package com.rota.copiloto.data

import android.content.Context
import android.net.Uri
import com.rota.copiloto.core.FuelCalculator
import com.rota.copiloto.core.FuelLog
import com.rota.copiloto.core.FuelSummary
import com.rota.copiloto.core.OfferLogEntry
import com.rota.copiloto.core.PricingSettings
import com.rota.copiloto.core.RecordedRide
import com.rota.copiloto.core.RideCalculator
import com.rota.copiloto.core.RideEvaluation
import com.rota.copiloto.core.RideOffer
import com.rota.copiloto.core.RideStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class RideRepository(context: Context) {

    private val db = LocalDatabase(context.applicationContext)
    private val store = SettingsStore(context.applicationContext)
    private val supabase = SupabaseClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow(store.loadSettings())
    val settings: StateFlow<PricingSettings> = _settings.asStateFlow()

    private val _rides = MutableStateFlow(db.getAllRides())
    val rides: StateFlow<List<RecordedRide>> = _rides.asStateFlow()

    private val _fuelLogs = MutableStateFlow(db.getAllFuelLogs())
    val fuelLogs: StateFlow<List<FuelLog>> = _fuelLogs.asStateFlow()

    private val _fuelSummary = MutableStateFlow(FuelCalculator.summarize(_fuelLogs.value))
    val fuelSummary: StateFlow<FuelSummary> = _fuelSummary.asStateFlow()

    init {
        applyAutoFuelToSettings()
    }

    private val _offerLogs = MutableStateFlow(db.getOfferLogs())
    val offerLogs: StateFlow<List<OfferLogEntry>> = _offerLogs.asStateFlow()

    private val _diagnostics = MutableStateFlow(db.getDiagnostics())
    val diagnostics: StateFlow<List<DiagnosticDump>> = _diagnostics.asStateFlow()

    private val _session = MutableStateFlow(store.loadSession())
    val session: StateFlow<AuthSession?> = _session.asStateFlow()

    private val _syncMessage = MutableStateFlow("")
    val syncMessage: StateFlow<String> = _syncMessage.asStateFlow()

    private val _lastSyncMs = MutableStateFlow(store.getLastSyncMs())
    val lastSyncMs: StateFlow<Long> = _lastSyncMs.asStateFlow()

    private val _accessibilityActive = MutableStateFlow(false)
    val accessibilityActive: StateFlow<Boolean> = _accessibilityActive.asStateFlow()

    fun setAccessibilityActive(active: Boolean) {
        _accessibilityActive.value = active
    }

    fun updateSettings(newSettings: PricingSettings, pushToCloud: Boolean = false) {
        store.saveSettings(newSettings)
        _settings.value = newSettings
        if (pushToCloud && _session.value != null) {
            scope.launch { pushRotaSettings() }
        }
    }

    fun toggleReadingPaused() {
        val updated = _settings.value.copy(readingPaused = !_settings.value.readingPaused)
        updateSettings(updated)
    }

    fun toggleGoHomeMode() {
        val updated = _settings.value.copy(goHomeMode = !_settings.value.goHomeMode)
        updateSettings(updated)
    }

    fun markMaintenanceDone(itemId: String, currentOdoKm: Double) {
        val updatedItems = _settings.value.maintenanceItems.map { item ->
            if (item.id == itemId) item.copy(lastOdoKm = currentOdoKm) else item
        }
        updateSettings(_settings.value.copy(maintenanceItems = updatedItems), pushToCloud = true)
    }

    suspend fun pushRotaSettings(): ApiResult<Unit> {
        val activeSession = ensureFreshSession()
            ?: return ApiResult.Err("Entre na sua conta Supabase primeiro.")
        return when (val res = supabase.pushRotaSettings(activeSession, _settings.value)) {
            is ApiResult.Ok -> {
                _syncMessage.value = "Metas e custos enviados ao Rota web"
                res
            }
            is ApiResult.Err -> {
                _syncMessage.value = res.message
                res
            }
        }
    }

    fun recordAcceptedRide(ride: RecordedRide) {
        db.upsertRide(ride)
        db.insertOfferLog(
            OfferLogEntry(
                timestampMs = ride.acceptedAtMs,
                sourceApp = ride.sourceApp,
                category = ride.category,
                grossFare = ride.offeredFare,
                totalKm = ride.totalKm,
                totalMinutes = ride.durationMinutes,
                netProfit = ride.netProfit,
                rating = ride.rating,
                accepted = true,
                passengerRating = ride.passengerRating,
                destinationHint = ride.destinationAddress,
                fingerprint = ride.fingerprint
            )
        )
        refreshLocal()
        syncPendingAsync()
    }

    fun recordCompletedRide(ride: RecordedRide) {
        val existing = db.getRide(ride.id)
        val merged = if (existing != null) {
            existing.copy(
                status = if (existing.status == RideStatus.CONFIRMED || existing.status == RideStatus.DISCARDED) {
                    existing.status
                } else {
                    RideStatus.COMPLETED
                },
                completedAtMs = ride.completedAtMs ?: System.currentTimeMillis(),
                updatedAtMs = System.currentTimeMillis(),
                synced = false
            )
        } else {
            ride
        }
        db.upsertRide(merged)
        refreshLocal()
        syncPendingAsync()
    }

    fun recordRefusedOffer(offer: RideOffer, evaluation: RideEvaluation) {
        db.insertOfferLog(
            OfferLogEntry(
                timestampMs = System.currentTimeMillis(),
                sourceApp = offer.sourceApp,
                category = offer.category,
                grossFare = offer.grossFare,
                totalKm = offer.totalKm,
                totalMinutes = offer.totalMinutes,
                netProfit = evaluation.netProfit,
                rating = evaluation.rating,
                accepted = false,
                passengerRating = offer.passengerRating,
                destinationHint = offer.destinationAddress,
                fingerprint = offer.fingerprint
            )
        )
        _offerLogs.value = db.getOfferLogs()
    }

    fun adjustRide(
        rideId: String,
        finalFare: Double,
        tips: Double,
        tolls: Double,
        totalKm: Double,
        durationMinutes: Double,
        notes: String,
        status: RideStatus = RideStatus.CONFIRMED
    ) {
        val current = db.getRide(rideId) ?: return
        val eval = RideCalculator.evaluateAmounts(
            grossFare = finalFare + tips + tolls,
            totalKm = totalKm,
            totalMinutes = durationMinutes,
            settings = _settings.value,
            passengerRating = current.passengerRating
        )
        val updated = current.copy(
            finalFare = finalFare,
            tips = tips,
            tolls = tolls,
            totalKm = totalKm,
            durationMinutes = durationMinutes,
            estimatedCost = eval.totalCost,
            netProfit = eval.netProfit,
            rating = eval.rating,
            notes = notes,
            status = status,
            updatedAtMs = System.currentTimeMillis(),
            synced = false
        )
        db.upsertRide(updated)
        refreshLocal()
        syncPendingAsync()
    }

    fun confirmRide(rideId: String) {
        val current = db.getRide(rideId) ?: return
        val updated = current.copy(
            status = RideStatus.CONFIRMED,
            updatedAtMs = System.currentTimeMillis(),
            synced = false
        )
        db.upsertRide(updated)
        refreshLocal()
        syncPendingAsync()
    }

    fun discardRide(rideId: String) {
        val current = db.getRide(rideId) ?: return
        val updated = current.copy(
            status = RideStatus.DISCARDED,
            updatedAtMs = System.currentTimeMillis(),
            synced = false
        )
        db.upsertRide(updated)
        refreshLocal()
        syncPendingAsync()
    }

    fun saveDiagnostic(screenKind: String, rawText: String) {
        if (!_settings.value.diagnosticCaptureEnabled) return
        db.insertDiagnostic(screenKind, rawText)
        _diagnostics.value = db.getDiagnostics()
    }

    fun clearDiagnostics() {
        db.clearDiagnostics()
        _diagnostics.value = emptyList()
    }

    fun saveFuelLog(log: FuelLog) {
        val normalized = log.copy(
            totalAmount = if (log.totalAmount > 0.0) log.totalAmount else RideCalculator.roundMoney(log.liters * log.pricePerLiter),
            updatedAtMs = System.currentTimeMillis(),
            synced = false
        )
        db.upsertFuelLog(normalized)
        refreshLocal()
        applyAutoFuelToSettings()
        syncPendingAsync()
    }

    fun deleteFuelLog(id: String) {
        val existing = _fuelLogs.value.firstOrNull { it.id == id } ?: return
        db.upsertFuelLog(
            existing.copy(
                deleted = true,
                updatedAtMs = System.currentTimeMillis(),
                synced = false
            )
        )
        refreshLocal()
        applyAutoFuelToSettings()
        syncPendingAsync()
    }

    private fun applyAutoFuelToSettings() {
        val summary = FuelCalculator.summarize(_fuelLogs.value)
        _fuelSummary.value = summary
        val maxOdo = _fuelLogs.value.filter { !it.deleted && it.odometerKm > 0.0 }
            .maxOfOrNull { it.odometerKm } ?: 0.0
        val applied = FuelCalculator.applyToSettings(_settings.value, summary).let { s ->
            if (maxOdo > s.currentOdometerFallbackKm) s.copy(currentOdometerFallbackKm = maxOdo) else s
        }
        if (applied != _settings.value) {
            store.saveSettings(applied)
            _settings.value = applied
        }
    }

    fun refreshLocal() {
        _rides.value = db.getAllRides()
        _offerLogs.value = db.getOfferLogs()
        _fuelLogs.value = db.getAllFuelLogs()
        _fuelSummary.value = FuelCalculator.summarize(_fuelLogs.value)
    }

    suspend fun signInWithPassword(email: String, password: String): ApiResult<Unit> {
        return when (val res = supabase.signInWithPassword(email, password)) {
            is ApiResult.Ok -> {
                store.saveSession(res.data)
                _session.value = res.data
                _syncMessage.value = "Conectado como ${res.data.email}"
                pullRotaSettings()
                syncPending()
                ApiResult.Ok(Unit)
            }
            is ApiResult.Err -> res
        }
    }

    suspend fun sendMagicLink(email: String): ApiResult<Unit> {
        val now = System.currentTimeMillis()
        if (now - store.getLastOtpRequestMs() < 60_000L) {
            return ApiResult.Err("Aguarde pelo menos 60 segundos entre pedidos de link.")
        }
        store.setLastOtpRequestMs(now)
        return supabase.sendMagicLink(email)
    }

    suspend fun verifyOtpCode(email: String, code: String): ApiResult<Unit> {
        return when (val res = supabase.verifyOtpCode(email, code)) {
            is ApiResult.Ok -> {
                store.saveSession(res.data)
                _session.value = res.data
                _syncMessage.value = "Conectado como ${res.data.email}"
                pullRotaSettings()
                syncPending()
                ApiResult.Ok(Unit)
            }
            is ApiResult.Err -> res
        }
    }

    fun handleAuthDeepLink(uri: Uri) {
        val fragment = uri.fragment.orEmpty()
        val params = fragment.split("&")
            .mapNotNull {
                val parts = it.split("=", limit = 2)
                if (parts.size == 2) parts[0] to Uri.decode(parts[1]) else null
            }
            .toMap()
        val access = params["access_token"] ?: uri.getQueryParameter("access_token") ?: return
        val refresh = params["refresh_token"] ?: uri.getQueryParameter("refresh_token") ?: return
        scope.launch {
            when (val res = supabase.fetchUser(access, refresh)) {
                is ApiResult.Ok -> {
                    store.saveSession(res.data)
                    _session.value = res.data
                    _syncMessage.value = "Conectado como ${res.data.email}"
                    pullRotaSettings()
                    syncPending()
                }
                is ApiResult.Err -> _syncMessage.value = res.message
            }
        }
    }

    fun signOut() {
        store.clearSession()
        _session.value = null
        _syncMessage.value = "Desconectado (dados seguem salvos neste aparelho)"
    }

    fun syncPendingAsync() {
        scope.launch { syncPending() }
    }

    suspend fun syncPending(): String {
        val activeSession = ensureFreshSession() ?: run {
            _syncMessage.value = "Salvo localmente (entre na conta para sincronizar)"
            return _syncMessage.value
        }

        val pendingRides = db.getUnsyncedRides()
        val pendingFuel = db.getUnsyncedFuelLogs()

        var syncedCount = 0
        var lastError: String? = null
        for (ride in pendingRides) {
            when (val res = supabase.upsertRide(activeSession, ride)) {
                is ApiResult.Ok -> {
                    db.markRideSynced(ride.id)
                    syncedCount++
                }
                is ApiResult.Err -> {
                    lastError = res.message
                    break
                }
            }
        }
        for (fuel in pendingFuel) {
            when (val res = supabase.upsertFuelLog(activeSession, fuel)) {
                is ApiResult.Ok -> {
                    db.markFuelLogSynced(fuel.id)
                    syncedCount++
                }
                is ApiResult.Err -> {
                    if (lastError == null) lastError = res.message
                    break
                }
            }
        }
        if (lastError == null) {
            val remoteFuel = supabase.fetchFuelLogs(activeSession)
            if (remoteFuel is ApiResult.Ok) {
                val localMap = db.getAllFuelLogs().associateBy { it.id }
                remoteFuel.data.forEach { remote ->
                    val local = localMap[remote.id]
                    if (local == null || remote.updatedAtMs >= local.updatedAtMs) {
                        db.upsertFuelLog(remote)
                    }
                }
            }
        }
        refreshLocal()
        applyAutoFuelToSettings()
        val now = System.currentTimeMillis()
        if (syncedCount > 0) {
            store.setLastSyncMs(now)
            _lastSyncMs.value = now
        }
        _syncMessage.value = when {
            lastError != null -> "Sincronização pendente: $lastError"
            syncedCount > 0 -> "$syncedCount registro(s) sincronizado(s) com o Rota"
            else -> "Tudo sincronizado com o Rota"
        }
        return _syncMessage.value
    }

    suspend fun pullRotaSettings(): ApiResult<PricingSettings> {
        val activeSession = ensureFreshSession()
            ?: return ApiResult.Err("Entre na sua conta Supabase primeiro.")
        return when (val res = supabase.fetchRotaSettings(activeSession, _settings.value)) {
            is ApiResult.Ok -> {
                updateSettings(res.data)
                _syncMessage.value = "Custos e metas importados do Rota web"
                res
            }
            is ApiResult.Err -> {
                _syncMessage.value = res.message
                res
            }
        }
    }

    private suspend fun ensureFreshSession(): AuthSession? {
        val current = _session.value ?: return null
        if (System.currentTimeMillis() < current.expiresAtMs) return current
        return when (val refreshed = supabase.refreshSession(current.refreshToken)) {
            is ApiResult.Ok -> {
                store.saveSession(refreshed.data)
                _session.value = refreshed.data
                refreshed.data
            }
            is ApiResult.Err -> {
                _syncMessage.value = "Sessão expirada: entre novamente (${refreshed.message})"
                null
            }
        }
    }
}

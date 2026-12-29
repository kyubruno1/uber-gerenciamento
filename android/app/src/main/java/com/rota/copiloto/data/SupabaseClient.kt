package com.rota.copiloto.data

import com.rota.copiloto.BuildConfig
import com.rota.copiloto.core.FuelLog
import com.rota.copiloto.core.MaintenanceItem
import com.rota.copiloto.core.PricingSettings
import com.rota.copiloto.core.RecordedRide
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class ApiResult<out T> {
    data class Ok<T>(val data: T) : ApiResult<T>()
    data class Err(val message: String, val code: String? = null) : ApiResult<Nothing>()
}

class SupabaseClient(
    private val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun signInWithPassword(email: String, password: String): ApiResult<AuthSession> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=password")
                .addHeader("apikey", publishableKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            executeAuthRequest(req)
        }

    suspend fun sendMagicLink(email: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("email", email.trim())
            .put("create_user", false)
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/otp?redirect_to=rota%3A%2F%2Fauth%2Fcallback")
            .addHeader("apikey", publishableKey)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    ApiResult.Ok(Unit)
                } else {
                    ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                }
            }
        }.getOrElse { ApiResult.Err("Falha de conexão: ${it.localizedMessage ?: "tente novamente"}") }
    }

    suspend fun verifyOtpCode(email: String, token: String): ApiResult<AuthSession> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("token", token.trim())
                .put("type", "email")
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/verify")
                .addHeader("apikey", publishableKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            executeAuthRequest(req)
        }

    suspend fun refreshSession(refreshToken: String): ApiResult<AuthSession> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("refresh_token", refreshToken)
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
                .addHeader("apikey", publishableKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            executeAuthRequest(req)
        }

    suspend fun fetchUser(accessToken: String, refreshToken: String): ApiResult<AuthSession> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/user")
                .addHeader("apikey", publishableKey)
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                    }
                    val obj = JSONObject(body)
                    ApiResult.Ok(
                        AuthSession(
                            accessToken = accessToken,
                            refreshToken = refreshToken,
                            userId = obj.getString("id"),
                            email = obj.optString("email", ""),
                            expiresAtMs = System.currentTimeMillis() + 55 * 60_000L
                        )
                    )
                }
            }.getOrElse { ApiResult.Err("Falha ao validar sessão: ${it.localizedMessage}") }
        }

    suspend fun upsertRide(session: AuthSession, ride: RecordedRide): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("id", ride.id)
                .put("user_id", session.userId)
                .put("source_app", ride.sourceApp)
                .put("status", ride.status.wireName)
                .put("ride_date", ride.rideDate)
                .put("accepted_at", ride.acceptedAtIso())
                .put("completed_at", ride.completedAtIso() ?: JSONObject.NULL)
                .put("category", ride.category)
                .put("pickup_address", ride.pickupAddress)
                .put("destination_address", ride.destinationAddress)
                .put("passenger_rating", ride.passengerRating ?: JSONObject.NULL)
                .put("offered_fare", ride.offeredFare)
                .put("final_fare", ride.finalFare)
                .put("tips", ride.tips)
                .put("tolls", ride.tolls)
                .put("pickup_km", ride.pickupKm)
                .put("trip_km", ride.tripKm)
                .put("total_km", ride.totalKm)
                .put("duration_minutes", ride.durationMinutes)
                .put("estimated_cost", ride.estimatedCost)
                .put("net_profit", ride.netProfit)
                .put("rating", ride.rating.name)
                .put("notes", ride.notes)
                .put("fingerprint", ride.fingerprint)
                .put("updated_at", ride.updatedAtIso())

            val req = Request.Builder()
                .url("$baseUrl/rest/v1/auto_rides?on_conflict=id")
                .addHeader("apikey", publishableKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            runCatching {
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        ApiResult.Ok(Unit)
                    } else {
                        ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                    }
                }
            }.getOrElse { ApiResult.Err("Sem conexão para sincronizar: ${it.localizedMessage}") }
        }

    suspend fun upsertFuelLog(session: AuthSession, log: FuelLog): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("id", log.id)
                .put("user_id", session.userId)
                .put("fill_date", log.fillDate)
                .put("filled_at", log.filledAtIso())
                .put("odometer_km", log.odometerKm)
                .put("liters", log.liters)
                .put("price_per_liter", log.pricePerLiter)
                .put("total_amount", log.totalAmount)
                .put("full_tank", log.fullTank)
                .put("station", log.station)
                .put("notes", log.notes)
                .put("deleted", log.deleted)
                .put("updated_at", log.updatedAtIso())

            val req = Request.Builder()
                .url("$baseUrl/rest/v1/fuel_logs?on_conflict=id")
                .addHeader("apikey", publishableKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            runCatching {
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) ApiResult.Ok(Unit)
                    else ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                }
            }.getOrElse { ApiResult.Err("Sem conexão para sincronizar abastecimento: ${it.localizedMessage}") }
        }

    suspend fun fetchFuelLogs(session: AuthSession): ApiResult<List<FuelLog>> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/fuel_logs?select=*&user_id=eq.${session.userId}&order=fill_date.desc&limit=200")
                .addHeader("apikey", publishableKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()

            runCatching {
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                    }
                    val arr = JSONArray(body)
                    val out = mutableListOf<FuelLog>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val filledAtMs = runCatching { Instant.parse(o.optString("filled_at")).toEpochMilli() }
                            .getOrDefault(System.currentTimeMillis())
                        val updatedAtMs = runCatching { Instant.parse(o.optString("updated_at")).toEpochMilli() }
                            .getOrDefault(filledAtMs)
                        out.add(
                            FuelLog(
                                id = o.getString("id"),
                                fillDate = o.optString("fill_date", ""),
                                filledAtMs = filledAtMs,
                                odometerKm = o.optDouble("odometer_km", 0.0),
                                liters = o.optDouble("liters", 0.0),
                                pricePerLiter = o.optDouble("price_per_liter", 0.0),
                                totalAmount = o.optDouble("total_amount", 0.0),
                                fullTank = o.optBoolean("full_tank", true),
                                station = o.optString("station", ""),
                                notes = o.optString("notes", ""),
                                deleted = o.optBoolean("deleted", false),
                                updatedAtMs = updatedAtMs,
                                synced = true
                            )
                        )
                    }
                    ApiResult.Ok(out)
                }
            }.getOrElse { ApiResult.Err("Falha ao buscar abastecimentos: ${it.localizedMessage}") }
        }

    suspend fun fetchRotaSettings(
        session: AuthSession,
        current: PricingSettings
    ): ApiResult<PricingSettings> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/driver_data?select=data&user_id=eq.${session.userId}")
            .addHeader("apikey", publishableKey)
            .addHeader("Authorization", "Bearer ${session.accessToken}")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                }
                val arr = JSONArray(body)
                if (arr.length() == 0) return@withContext ApiResult.Ok(current)
                val settingsObj = arr.getJSONObject(0)
                    .optJSONObject("data")
                    ?.optJSONObject("settings")
                    ?: return@withContext ApiResult.Ok(current)
                val copilot = settingsObj.optJSONObject("copilot")

                ApiResult.Ok(
                    current.copy(
                        vehicleName = settingsObj.optString("name", current.vehicleName),
                        fuelMethod = settingsObj.optString("fuelMethod", current.fuelMethod),
                        consumptionKmPerL = settingsObj.optDouble("consumption", current.consumptionKmPerL)
                            .takeIf { it.isFinite() && it > 0.0 } ?: current.consumptionKmPerL,
                        fuelPricePerL = settingsObj.optDouble("fuelPrice", current.fuelPricePerL)
                            .takeIf { it.isFinite() && it >= 0.0 } ?: current.fuelPricePerL,
                        maintenancePerKm = settingsObj.optDouble("maintenanceRate", current.maintenancePerKm)
                            .takeIf { it.isFinite() && it >= 0.0 } ?: current.maintenancePerKm,
                        tiresPerKm = settingsObj.optDouble("tiresRate", current.tiresPerKm)
                            .takeIf { it.isFinite() && it >= 0.0 } ?: current.tiresPerKm,
                        greenMinPerKm = copilot?.optDouble("greenMinPerKm", current.greenMinPerKm)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.greenMinPerKm,
                        yellowMinPerKm = copilot?.optDouble("yellowMinPerKm", current.yellowMinPerKm)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.yellowMinPerKm,
                        greenMinPerHour = copilot?.optDouble("greenMinPerHour", current.greenMinPerHour)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.greenMinPerHour,
                        yellowMinPerHour = copilot?.optDouble("yellowMinPerHour", current.yellowMinPerHour)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.yellowMinPerHour,
                        greenMinNetProfit = copilot?.optDouble("greenMinNetProfit", current.greenMinNetProfit)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.greenMinNetProfit,
                        avoidAreas = copilot?.optString("avoidAreas", current.avoidAreas) ?: current.avoidAreas,
                        homeAreas = copilot?.optString("homeAreas", current.homeAreas) ?: current.homeAreas,
                        goalMode = copilot?.optString("goalMode", current.goalMode) ?: current.goalMode,
                        dailyGoalAmount = copilot?.optDouble("dailyGoalAmount", current.dailyGoalAmount)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.dailyGoalAmount,
                        weeklyGoalAmount = copilot?.optDouble("weeklyGoalAmount", current.weeklyGoalAmount)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.weeklyGoalAmount,
                        monthlyGoalAmount = copilot?.optDouble("monthlyGoalAmount", current.monthlyGoalAmount)
                            ?.takeIf { it.isFinite() && it >= 0.0 } ?: current.monthlyGoalAmount,
                        maintenanceItems = copilot?.optJSONArray("maintenanceItems")?.let { arr ->
                            val items = mutableListOf<MaintenanceItem>()
                            for (i in 0 until arr.length()) {
                                val o = arr.optJSONObject(i) ?: continue
                                items.add(
                                    MaintenanceItem(
                                        id = o.optString("id", "m-$i"),
                                        name = o.optString("name", "Manutenção"),
                                        intervalKm = o.optDouble("intervalKm", 10_000.0),
                                        lastOdoKm = o.optDouble("lastOdoKm", 0.0)
                                    )
                                )
                            }
                            if (items.isNotEmpty()) items else current.maintenanceItems
                        } ?: current.maintenanceItems
                    )
                )
            }
        }.getOrElse { ApiResult.Err("Falha ao buscar configurações: ${it.localizedMessage}") }
    }

    /**
     * Sincronização bidirecional segura: lê driver_data.data, preserva shifts/expenses/imports/fixed
     * e mescla apenas os campos de settings e settings.copilot.
     */
    suspend fun pushRotaSettings(
        session: AuthSession,
        settings: PricingSettings
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val getReq = Request.Builder()
            .url("$baseUrl/rest/v1/driver_data?select=data&user_id=eq.${session.userId}")
            .addHeader("apikey", publishableKey)
            .addHeader("Authorization", "Bearer ${session.accessToken}")
            .get()
            .build()

        runCatching {
            val rootData = http.newCall(getReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                }
                val arr = JSONArray(body)
                if (arr.length() > 0) arr.getJSONObject(0).optJSONObject("data") ?: JSONObject()
                else JSONObject()
            }

            val settingsObj = rootData.optJSONObject("settings") ?: JSONObject()
            val copilotObj = settingsObj.optJSONObject("copilot") ?: JSONObject()
            val maintArr = JSONArray()
            settings.maintenanceItems.forEach { item ->
                maintArr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("name", item.name)
                        .put("intervalKm", item.intervalKm)
                        .put("lastOdoKm", item.lastOdoKm)
                )
            }

            copilotObj
                .put("greenMinPerKm", settings.greenMinPerKm)
                .put("yellowMinPerKm", settings.yellowMinPerKm)
                .put("greenMinPerHour", settings.greenMinPerHour)
                .put("yellowMinPerHour", settings.yellowMinPerHour)
                .put("greenMinNetProfit", settings.greenMinNetProfit)
                .put("passengerGreenMinRating", settings.passengerGreenMinRating)
                .put("passengerYellowMinRating", settings.passengerYellowMinRating)
                .put("avoidAreas", settings.avoidAreas)
                .put("homeAreas", settings.homeAreas)
                .put("goalMode", settings.goalMode)
                .put("dailyGoalAmount", settings.dailyGoalAmount)
                .put("weeklyGoalAmount", settings.weeklyGoalAmount)
                .put("monthlyGoalAmount", settings.monthlyGoalAmount)
                .put("maintenanceItems", maintArr)

            settingsObj
                .put("name", settings.vehicleName)
                .put("fuelMethod", settings.fuelMethod)
                .put("consumption", settings.consumptionKmPerL)
                .put("fuelPrice", settings.fuelPricePerL)
                .put("maintenanceRate", settings.maintenancePerKm)
                .put("tiresRate", settings.tiresPerKm)
                .put("copilot", copilotObj)

            rootData.put("settings", settingsObj)

            val payload = JSONObject()
                .put("user_id", session.userId)
                .put("data", rootData)
                .put("updated_at", Instant.now().toString())

            val upsertReq = Request.Builder()
                .url("$baseUrl/rest/v1/driver_data?on_conflict=user_id")
                .addHeader("apikey", publishableKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            http.newCall(upsertReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) ApiResult.Ok(Unit)
                else ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
            }
        }.getOrElse { ApiResult.Err("Falha ao enviar metas ao Rota: ${it.localizedMessage}") }
    }

    private fun executeAuthRequest(req: Request): ApiResult<AuthSession> {
        return runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return ApiResult.Err(parseFriendlyError(body, resp.code), extractErrorCode(body))
                }
                val json = JSONObject(body)
                val access = json.getString("access_token")
                val refresh = json.getString("refresh_token")
                val expiresIn = json.optLong("expires_in", 3600L)
                val user = json.optJSONObject("user")
                val userId = user?.optString("id").orEmpty()
                val email = user?.optString("email").orEmpty()
                ApiResult.Ok(
                    AuthSession(
                        accessToken = access,
                        refreshToken = refresh,
                        userId = userId,
                        email = email,
                        expiresAtMs = System.currentTimeMillis() + (expiresIn - 60L).coerceAtLeast(60L) * 1000L
                    )
                )
            }
        }.getOrElse { ApiResult.Err("Erro de rede: ${it.localizedMessage ?: "tente novamente"}") }
    }

    private fun extractErrorCode(body: String): String? {
        return runCatching {
            val obj = JSONObject(body)
            obj.optString("error_code").ifBlank { obj.optString("code") }.ifBlank { null }
        }.getOrNull()
    }

    private fun parseFriendlyError(body: String, httpCode: Int): String {
        val code = extractErrorCode(body)
        return when (code) {
            "over_email_send_rate_limit" ->
                "O Supabase atingiu o limite de e-mails do projeto (2/hora no envio padrão). Use e-mail e senha ou aguarde a cota liberar."
            "over_request_rate_limit" ->
                "Muitas tentativas em pouco tempo. Aguarde alguns minutos."
            "invalid_credentials" ->
                "E-mail ou senha inválidos."
            "PGRST205", "42P01" ->
                "A tabela auto_rides ainda não foi criada no Supabase. Execute o arquivo supabase-schema.sql no SQL Editor."
            else -> runCatching {
                val obj = JSONObject(body)
                obj.optString("msg")
                    .ifBlank { obj.optString("message") }
                    .ifBlank { obj.optString("error_description") }
                    .ifBlank { "Erro HTTP $httpCode" }
            }.getOrDefault("Erro HTTP $httpCode")
        }
    }
}

package com.rota.copiloto.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rota.copiloto.core.OfferLogEntry
import com.rota.copiloto.core.RecordedRide
import com.rota.copiloto.core.RideStatus
import com.rota.copiloto.core.TrafficRating

data class DiagnosticDump(
    val id: Long,
    val timestampMs: Long,
    val screenKind: String,
    val rawText: String
)

class LocalDatabase(context: Context) : SQLiteOpenHelper(context, "rota_copiloto.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE rides (
                id TEXT PRIMARY KEY,
                source_app TEXT NOT NULL,
                status TEXT NOT NULL,
                ride_date TEXT NOT NULL,
                accepted_at_ms INTEGER NOT NULL,
                completed_at_ms INTEGER,
                category TEXT NOT NULL,
                pickup_address TEXT NOT NULL,
                destination_address TEXT NOT NULL,
                offered_fare REAL NOT NULL,
                final_fare REAL NOT NULL,
                tips REAL NOT NULL,
                tolls REAL NOT NULL,
                pickup_km REAL NOT NULL,
                trip_km REAL NOT NULL,
                total_km REAL NOT NULL,
                duration_minutes REAL NOT NULL,
                estimated_cost REAL NOT NULL,
                net_profit REAL NOT NULL,
                rating TEXT NOT NULL,
                notes TEXT NOT NULL,
                fingerprint TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                synced INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_rides_date ON rides(ride_date DESC, accepted_at_ms DESC)")

        db.execSQL(
            """
            CREATE TABLE offer_logs (
                id TEXT PRIMARY KEY,
                timestamp_ms INTEGER NOT NULL,
                source_app TEXT NOT NULL,
                category TEXT NOT NULL,
                gross_fare REAL NOT NULL,
                total_km REAL NOT NULL,
                total_minutes REAL NOT NULL,
                net_profit REAL NOT NULL,
                rating TEXT NOT NULL,
                accepted INTEGER NOT NULL,
                destination_hint TEXT NOT NULL,
                fingerprint TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_offer_logs_ts ON offer_logs(timestamp_ms DESC)")

        db.execSQL(
            """
            CREATE TABLE diagnostics (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                screen_kind TEXT NOT NULL,
                raw_text TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun upsertRide(ride: RecordedRide) {
        val values = ContentValues().apply {
            put("id", ride.id)
            put("source_app", ride.sourceApp)
            put("status", ride.status.wireName)
            put("ride_date", ride.rideDate)
            put("accepted_at_ms", ride.acceptedAtMs)
            if (ride.completedAtMs != null) put("completed_at_ms", ride.completedAtMs) else putNull("completed_at_ms")
            put("category", ride.category)
            put("pickup_address", ride.pickupAddress)
            put("destination_address", ride.destinationAddress)
            put("offered_fare", ride.offeredFare)
            put("final_fare", ride.finalFare)
            put("tips", ride.tips)
            put("tolls", ride.tolls)
            put("pickup_km", ride.pickupKm)
            put("trip_km", ride.tripKm)
            put("total_km", ride.totalKm)
            put("duration_minutes", ride.durationMinutes)
            put("estimated_cost", ride.estimatedCost)
            put("net_profit", ride.netProfit)
            put("rating", ride.rating.name)
            put("notes", ride.notes)
            put("fingerprint", ride.fingerprint)
            put("updated_at_ms", ride.updatedAtMs)
            put("synced", if (ride.synced) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("rides", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getRide(id: String): RecordedRide? {
        readableDatabase.rawQuery("SELECT * FROM rides WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) readRide(c) else null
        }
    }

    fun getAllRides(limit: Int = 500): List<RecordedRide> {
        val list = mutableListOf<RecordedRide>()
        readableDatabase.rawQuery(
            "SELECT * FROM rides ORDER BY accepted_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(readRide(c))
        }
        return list
    }

    fun getUnsyncedRides(): List<RecordedRide> {
        val list = mutableListOf<RecordedRide>()
        readableDatabase.rawQuery(
            "SELECT * FROM rides WHERE synced = 0 ORDER BY updated_at_ms ASC LIMIT 100",
            null
        ).use { c ->
            while (c.moveToNext()) list.add(readRide(c))
        }
        return list
    }

    fun markRideSynced(id: String) {
        val values = ContentValues().apply { put("synced", 1) }
        writableDatabase.update("rides", values, "id = ?", arrayOf(id))
    }

    fun deleteRideHard(id: String) {
        writableDatabase.delete("rides", "id = ?", arrayOf(id))
    }

    fun insertOfferLog(entry: OfferLogEntry) {
        val values = ContentValues().apply {
            put("id", entry.id)
            put("timestamp_ms", entry.timestampMs)
            put("source_app", entry.sourceApp)
            put("category", entry.category)
            put("gross_fare", entry.grossFare)
            put("total_km", entry.totalKm)
            put("total_minutes", entry.totalMinutes)
            put("net_profit", entry.netProfit)
            put("rating", entry.rating.name)
            put("accepted", if (entry.accepted) 1 else 0)
            put("destination_hint", entry.destinationHint)
            put("fingerprint", entry.fingerprint)
        }
        writableDatabase.insertWithOnConflict("offer_logs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.execSQL(
            "DELETE FROM offer_logs WHERE id NOT IN (SELECT id FROM offer_logs ORDER BY timestamp_ms DESC LIMIT 300)"
        )
    }

    fun getOfferLogs(limit: Int = 150): List<OfferLogEntry> {
        val list = mutableListOf<OfferLogEntry>()
        readableDatabase.rawQuery(
            "SELECT * FROM offer_logs ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val rating = runCatching { TrafficRating.valueOf(c.getString(c.getColumnIndexOrThrow("rating"))) }
                    .getOrDefault(TrafficRating.YELLOW)
                list.add(
                    OfferLogEntry(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms")),
                        sourceApp = c.getString(c.getColumnIndexOrThrow("source_app")),
                        category = c.getString(c.getColumnIndexOrThrow("category")),
                        grossFare = c.getDouble(c.getColumnIndexOrThrow("gross_fare")),
                        totalKm = c.getDouble(c.getColumnIndexOrThrow("total_km")),
                        totalMinutes = c.getDouble(c.getColumnIndexOrThrow("total_minutes")),
                        netProfit = c.getDouble(c.getColumnIndexOrThrow("net_profit")),
                        rating = rating,
                        accepted = c.getInt(c.getColumnIndexOrThrow("accepted")) == 1,
                        destinationHint = c.getString(c.getColumnIndexOrThrow("destination_hint")),
                        fingerprint = c.getString(c.getColumnIndexOrThrow("fingerprint"))
                    )
                )
            }
        }
        return list
    }

    fun insertDiagnostic(screenKind: String, rawText: String, timestampMs: Long = System.currentTimeMillis()) {
        val values = ContentValues().apply {
            put("timestamp_ms", timestampMs)
            put("screen_kind", screenKind)
            put("raw_text", rawText.take(2500))
        }
        writableDatabase.insert("diagnostics", null, values)
        writableDatabase.execSQL(
            "DELETE FROM diagnostics WHERE id NOT IN (SELECT id FROM diagnostics ORDER BY id DESC LIMIT 30)"
        )
    }

    fun getDiagnostics(limit: Int = 20): List<DiagnosticDump> {
        val list = mutableListOf<DiagnosticDump>()
        readableDatabase.rawQuery(
            "SELECT * FROM diagnostics ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    DiagnosticDump(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms")),
                        screenKind = c.getString(c.getColumnIndexOrThrow("screen_kind")),
                        rawText = c.getString(c.getColumnIndexOrThrow("raw_text"))
                    )
                )
            }
        }
        return list
    }

    fun clearDiagnostics() {
        writableDatabase.delete("diagnostics", null, null)
    }

    private fun readRide(c: android.database.Cursor): RecordedRide {
        val completedIdx = c.getColumnIndexOrThrow("completed_at_ms")
        val rating = runCatching { TrafficRating.valueOf(c.getString(c.getColumnIndexOrThrow("rating"))) }
            .getOrDefault(TrafficRating.YELLOW)
        return RecordedRide(
            id = c.getString(c.getColumnIndexOrThrow("id")),
            sourceApp = c.getString(c.getColumnIndexOrThrow("source_app")),
            status = RideStatus.fromWire(c.getString(c.getColumnIndexOrThrow("status"))),
            rideDate = c.getString(c.getColumnIndexOrThrow("ride_date")),
            acceptedAtMs = c.getLong(c.getColumnIndexOrThrow("accepted_at_ms")),
            completedAtMs = if (c.isNull(completedIdx)) null else c.getLong(completedIdx),
            category = c.getString(c.getColumnIndexOrThrow("category")),
            pickupAddress = c.getString(c.getColumnIndexOrThrow("pickup_address")),
            destinationAddress = c.getString(c.getColumnIndexOrThrow("destination_address")),
            offeredFare = c.getDouble(c.getColumnIndexOrThrow("offered_fare")),
            finalFare = c.getDouble(c.getColumnIndexOrThrow("final_fare")),
            tips = c.getDouble(c.getColumnIndexOrThrow("tips")),
            tolls = c.getDouble(c.getColumnIndexOrThrow("tolls")),
            pickupKm = c.getDouble(c.getColumnIndexOrThrow("pickup_km")),
            tripKm = c.getDouble(c.getColumnIndexOrThrow("trip_km")),
            totalKm = c.getDouble(c.getColumnIndexOrThrow("total_km")),
            durationMinutes = c.getDouble(c.getColumnIndexOrThrow("duration_minutes")),
            estimatedCost = c.getDouble(c.getColumnIndexOrThrow("estimated_cost")),
            netProfit = c.getDouble(c.getColumnIndexOrThrow("net_profit")),
            rating = rating,
            notes = c.getString(c.getColumnIndexOrThrow("notes")),
            fingerprint = c.getString(c.getColumnIndexOrThrow("fingerprint")),
            updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
            synced = c.getInt(c.getColumnIndexOrThrow("synced")) == 1
        )
    }
}

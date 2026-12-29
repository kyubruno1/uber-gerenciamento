package com.rota.copiloto.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rota.copiloto.core.FuelLog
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

class LocalDatabase(context: Context) : SQLiteOpenHelper(context, "rota_copiloto.db", null, 2) {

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
                passenger_rating REAL,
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
                passenger_rating REAL,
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
        createFuelLogsTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE rides ADD COLUMN passenger_rating REAL") }
            runCatching { db.execSQL("ALTER TABLE offer_logs ADD COLUMN passenger_rating REAL") }
            createFuelLogsTable(db)
        }
    }

    private fun createFuelLogsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fuel_logs (
                id TEXT PRIMARY KEY,
                fill_date TEXT NOT NULL,
                filled_at_ms INTEGER NOT NULL,
                odometer_km REAL NOT NULL,
                liters REAL NOT NULL,
                price_per_liter REAL NOT NULL,
                total_amount REAL NOT NULL,
                full_tank INTEGER NOT NULL DEFAULT 1,
                station TEXT NOT NULL,
                notes TEXT NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL,
                synced INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_fuel_logs_date ON fuel_logs(fill_date DESC, odometer_km DESC)")
    }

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
            if (ride.passengerRating != null) put("passenger_rating", ride.passengerRating) else putNull("passenger_rating")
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
            if (entry.passengerRating != null) put("passenger_rating", entry.passengerRating) else putNull("passenger_rating")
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
                        passengerRating = c.getColumnIndex("passenger_rating").takeIf { it >= 0 && !c.isNull(it) }?.let { c.getDouble(it) },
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

    fun upsertFuelLog(log: FuelLog) {
        val values = ContentValues().apply {
            put("id", log.id)
            put("fill_date", log.fillDate)
            put("filled_at_ms", log.filledAtMs)
            put("odometer_km", log.odometerKm)
            put("liters", log.liters)
            put("price_per_liter", log.pricePerLiter)
            put("total_amount", log.totalAmount)
            put("full_tank", if (log.fullTank) 1 else 0)
            put("station", log.station)
            put("notes", log.notes)
            put("deleted", if (log.deleted) 1 else 0)
            put("updated_at_ms", log.updatedAtMs)
            put("synced", if (log.synced) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("fuel_logs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllFuelLogs(limit: Int = 300): List<FuelLog> {
        val list = mutableListOf<FuelLog>()
        readableDatabase.rawQuery(
            "SELECT * FROM fuel_logs ORDER BY fill_date DESC, filled_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(readFuelLog(c))
        }
        return list
    }

    fun getUnsyncedFuelLogs(): List<FuelLog> {
        val list = mutableListOf<FuelLog>()
        readableDatabase.rawQuery(
            "SELECT * FROM fuel_logs WHERE synced = 0 ORDER BY updated_at_ms ASC LIMIT 100",
            null
        ).use { c ->
            while (c.moveToNext()) list.add(readFuelLog(c))
        }
        return list
    }

    fun markFuelLogSynced(id: String) {
        val values = ContentValues().apply { put("synced", 1) }
        writableDatabase.update("fuel_logs", values, "id = ?", arrayOf(id))
    }

    private fun readFuelLog(c: android.database.Cursor): FuelLog = FuelLog(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        fillDate = c.getString(c.getColumnIndexOrThrow("fill_date")),
        filledAtMs = c.getLong(c.getColumnIndexOrThrow("filled_at_ms")),
        odometerKm = c.getDouble(c.getColumnIndexOrThrow("odometer_km")),
        liters = c.getDouble(c.getColumnIndexOrThrow("liters")),
        pricePerLiter = c.getDouble(c.getColumnIndexOrThrow("price_per_liter")),
        totalAmount = c.getDouble(c.getColumnIndexOrThrow("total_amount")),
        fullTank = c.getInt(c.getColumnIndexOrThrow("full_tank")) == 1,
        station = c.getString(c.getColumnIndexOrThrow("station")),
        notes = c.getString(c.getColumnIndexOrThrow("notes")),
        deleted = c.getInt(c.getColumnIndexOrThrow("deleted")) == 1,
        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
        synced = c.getInt(c.getColumnIndexOrThrow("synced")) == 1
    )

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
            passengerRating = c.getColumnIndex("passenger_rating").takeIf { it >= 0 && !c.isNull(it) }?.let { c.getDouble(it) },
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

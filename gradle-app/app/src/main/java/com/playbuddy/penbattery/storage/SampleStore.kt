package com.playbuddy.penbattery.storage

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Per-pen sample series and sealed cycles. The v3 SQLite schema is kept byte-for-byte compatible
 * with 2.9 so an older APK can still open data written by the Compose implementation.
 */
class SampleStore(
    context: Context,
    private val history: HistoryStore,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val appContext = context.applicationContext

    fun record(address: String?, pct: Int) {
        if (pct !in 0..100) return
        database(address).use { helper ->
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                recordLocked(address, db, pct)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun recordLocked(address: String?, db: SQLiteDatabase, pct: Int) {
        var lastTs = -1L
        var lastPct = -1
        db.rawQuery("SELECT ts, pct FROM samples ORDER BY ts DESC LIMIT 1", null).use { cursor ->
            if (cursor.moveToFirst()) {
                lastTs = cursor.getLong(0)
                lastPct = cursor.getInt(1)
            }
        }
        val open = openStart(db)
        val lastEnd = latestEnd(db)
        val now = maxOf(nowMillis(), maxOf(lastTs, maxOf(open, lastEnd)) + 1)
        val boundary = ((pct <= LOW_PCT || pct == FULL_PCT) && open > lastTs) ||
            (pct == FULL_PCT && lastEnd > lastTs)
        if (lastPct == pct && now - lastTs < DEDUP_MS && !boundary) return

        db.insertOrThrow("samples", null, ContentValues().apply {
            put("ts", now)
            put("pct", pct)
        })
        if (pct >= FULL_PCT) closeOpen(db, now)
        if (pct <= LOW_PCT) sealInto(address, db)

        db.execSQL(
            "DELETE FROM samples WHERE ts < " +
                "(SELECT MIN(ts) FROM (SELECT ts FROM samples ORDER BY ts DESC LIMIT ?))",
            arrayOf<Any>(MAX_POINTS),
        )
    }

    fun recent(address: String?, days: Int): List<SamplePoint> {
        val today = Instant.ofEpochMilli(nowMillis()).atZone(zone).toLocalDate()
        val from = today.minusDays((days - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val result = mutableListOf<SamplePoint>()
        database(address).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT ts, pct FROM samples WHERE ts >= ? ORDER BY ts ASC",
                arrayOf(from.toString()),
            ).use { cursor ->
                while (cursor.moveToNext()) result += SamplePoint(cursor.getLong(0), cursor.getInt(1))
            }
        }
        return result
    }

    fun cycle(address: String?, days: Int, seedStartMs: Long): Cycle {
        var start = if (seedStartMs > 0) seedStartMs else -1L
        var end = -1L
        recent(address, days).forEach { point ->
            if (point.pct >= FULL_PCT) {
                start = point.ts
                end = -1L
            } else if (start > 0 && point.ts > start && end < 0 && point.pct <= LOW_PCT) {
                end = point.ts
            }
        }

        var sealedStart = -1L
        var sealedEnd = -1L
        var sealedManual = false
        var lastEnd = -1L
        sealed(address).forEach { cycle ->
            if (cycle.endTs > lastEnd) lastEnd = cycle.endTs
            if (cycle.startTs > sealedStart) {
                sealedStart = cycle.startTs
                sealedEnd = cycle.endTs
                sealedManual = cycle.manual
            }
        }

        val open = openStart(address)
        if (sealedStart > start) start = sealedStart
        if (open > start) start = open

        var manual = false
        if (start > 0 && start == sealedStart) {
            end = sealedEnd
            manual = sealedManual
        } else if (start > 0 && start == open) {
            end = -1L
        }
        if (end < 0 && start > 0 && start < lastEnd) start = -1L
        return Cycle(start, end, manual)
    }

    fun endNow(address: String?, days: Int): Boolean {
        val cycle = cycle(address, days, history.lastFullTs(address))
        if (cycle.startTs <= 0 || cycle.endTs > 0) return false
        database(address).use { helper ->
            val db = helper.writableDatabase
            val end = maxOf(nowMillis(), maxOf(cycle.startTs, latestSample(db)) + 1)
            return sealRow(db, cycle.startTs, end, manual = true)
        }
    }

    fun startNow(address: String?, days: Int): Boolean {
        val cycle = cycle(address, days, history.lastFullTs(address))
        if (cycle.startTs > 0 && cycle.endTs <= 0) return false
        database(address).use { helper ->
            val db = helper.writableDatabase
            val prior = maxOf(latestSample(db), latestEnd(db))
            val values = ContentValues().apply {
                put("start_ts", maxOf(nowMillis(), prior + 1))
                put("end_ts", 0)
            }
            return db.insertWithOnConflict("cycles", null, values, SQLiteDatabase.CONFLICT_IGNORE) > 0
        }
    }

    fun sealCompleted(address: String?): Int =
        database(address).use { helper -> sealInto(address, helper.writableDatabase) }

    private fun sealInto(address: String?, db: SQLiteDatabase): Int {
        var added = 0
        var start = -1L
        var lastEnd = latestEnd(db)
        var open = openStart(db)
        db.rawQuery("SELECT ts, pct FROM samples ORDER BY ts ASC", null).use { cursor ->
            while (cursor.moveToNext()) {
                val ts = cursor.getLong(0)
                val pct = cursor.getInt(1)
                if (pct >= FULL_PCT) {
                    if (open > 0 && open < ts) {
                        if (sealRow(db, open, ts, manual = false)) added++
                        open = -1L
                        lastEnd = maxOf(ts, lastEnd)
                    }
                    start = ts
                } else if (pct <= LOW_PCT) {
                    if (open > start && open > 0 && open < ts) {
                        if (sealRow(db, open, ts, manual = false)) {
                            added++
                            lastEnd = maxOf(ts, lastEnd)
                            Log.i(TAG, "Sealed manual cycle $open -> $ts")
                        }
                        open = -1L
                        start = -1L
                        continue
                    }
                    val candidate = if (start > 0) start else history.lastFullBefore(address, ts)
                    if (candidate <= 0) {
                        Log.i(TAG, "Low reading $pct% at $ts has no observed full start")
                    } else if (start > 0 || candidate > lastEnd) {
                        if (sealRow(db, candidate, ts, manual = false)) {
                            added++
                            lastEnd = maxOf(ts, lastEnd)
                            Log.i(TAG, "Sealed cycle $candidate -> $ts")
                        }
                    }
                    start = -1L
                }
            }
        }
        return added
    }

    private fun sealRow(db: SQLiteDatabase, startTs: Long, endTs: Long, manual: Boolean): Boolean {
        val values = ContentValues().apply {
            put("end_ts", endTs)
            put("manual", if (manual) 1 else 0)
        }
        val updated = db.update(
            "cycles",
            values,
            "start_ts = ? AND end_ts = 0",
            arrayOf(startTs.toString()),
        )
        if (updated > 0) return true
        values.put("start_ts", startTs)
        return db.insertWithOnConflict("cycles", null, values, SQLiteDatabase.CONFLICT_IGNORE) > 0
    }

    private fun closeOpen(db: SQLiteDatabase, ts: Long) {
        db.update(
            "cycles",
            ContentValues().apply { put("end_ts", ts) },
            "end_ts = 0 AND start_ts < ?",
            arrayOf(ts.toString()),
        )
    }

    fun sealed(address: String?): List<SealedCycle> {
        val result = mutableListOf<SealedCycle>()
        database(address).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT idx, start_ts, end_ts, manual FROM cycles WHERE end_ts > 0 ORDER BY idx ASC",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result += SealedCycle(
                        index = cursor.getInt(0),
                        startTs = cursor.getLong(1),
                        endTs = cursor.getLong(2),
                        manual = cursor.getInt(3) != 0,
                    )
                }
            }
        }
        return result
    }

    fun lastBetween(address: String?, from: Long, to: Long): SamplePoint? {
        database(address).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT ts, pct FROM samples WHERE ts >= ? AND ts <= ? ORDER BY ts DESC LIMIT 1",
                arrayOf(from.toString(), to.toString()),
            ).use { cursor ->
                if (cursor.moveToFirst()) return SamplePoint(cursor.getLong(0), cursor.getInt(1))
            }
        }
        return null
    }

    fun countBetween(address: String?, from: Long, to: Long): Int {
        database(address).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT COUNT(*) FROM samples WHERE ts >= ? AND ts <= ?",
                arrayOf(from.toString(), to.toString()),
            ).use { cursor ->
                if (cursor.moveToFirst()) return cursor.getInt(0)
            }
        }
        return 0
    }

    fun count(address: String?): Int {
        database(address).use { helper ->
            helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM samples", null).use { cursor ->
                return if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        }
    }

    fun hasLegacyData(): Boolean {
        if (history.countDays(null) > 0) return true
        if (!appContext.getDatabasePath(dbName(null)).exists()) return false
        database(null).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT EXISTS(SELECT 1 FROM samples) OR EXISTS(SELECT 1 FROM cycles)",
                null,
            ).use { cursor -> return cursor.moveToFirst() && cursor.getInt(0) != 0 }
        }
    }

    fun clear(address: String?) {
        database(address).use { helper ->
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                db.delete("samples", null, null)
                db.delete("cycles", null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun openStart(address: String?): Long =
        database(address).use { latestTimestamp(it.readableDatabase, "SELECT MAX(start_ts) FROM cycles WHERE end_ts = 0") }

    private fun openStart(db: SQLiteDatabase): Long =
        latestTimestamp(db, "SELECT MAX(start_ts) FROM cycles WHERE end_ts = 0")

    private fun latestEnd(db: SQLiteDatabase): Long =
        latestTimestamp(db, "SELECT MAX(end_ts) FROM cycles WHERE end_ts > 0")

    private fun latestSample(db: SQLiteDatabase): Long =
        latestTimestamp(db, "SELECT MAX(ts) FROM samples")

    private fun latestTimestamp(db: SQLiteDatabase, query: String): Long =
        db.rawQuery(query, null).use { cursor: Cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
        }

    private fun database(address: String?): Db = Db(address)

    private inner class Db(address: String?) :
        SQLiteOpenHelper(appContext, dbName(address), null, DATABASE_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE samples (ts INTEGER PRIMARY KEY, pct INTEGER NOT NULL)")
            createCycles(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                createCycles(db)
            } else if (oldVersion < 3) {
                db.execSQL("ALTER TABLE cycles ADD COLUMN manual INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    companion object {
        const val DATABASE_VERSION = 3
        const val FULL_PCT = 100
        const val LOW_PCT = 10
        const val DEDUP_MS = 10 * 60_000L
        const val MAX_POINTS = 20_000
        private const val TAG = "SampleStore"

        fun dbName(address: String?): String =
            "pen_battery_samples${penStorageSuffix(address)}.db"

        private fun createCycles(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS cycles (" +
                    "idx INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "start_ts INTEGER UNIQUE NOT NULL, " +
                    "end_ts INTEGER NOT NULL, " +
                    "manual INTEGER NOT NULL DEFAULT 0)",
            )
        }
    }
}

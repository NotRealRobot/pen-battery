package com.playbuddy.penbattery.storage

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import java.time.ZoneId

/** 保留 2.9 的 v3 表、文件名和周期主键，升级及回退都不要求重建历史。 */
class SampleStore(
    context: Context,
    private val history: HistoryStore,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val appContext = context.applicationContext
    private val prepared = mutableSetOf<String?>()

    // 一次只有一支笔采集。所有实例共用写锁，避免两个 helper 之间的检查/写入竞争。
    private inline fun <T> write(address: String?, block: (SQLiteDatabase) -> T): T =
        synchronized(writer) {
            database(address).use { helper ->
                helper.writableDatabase.transaction { block(this) }
            }
        }

    /** 每次打开一份旧历史只补一次。开始遍历前持有写事务，清空后不能再回放旧游标。 */
    fun prepare(address: String?) = synchronized(writer) {
        if (address !in prepared) {
            sealCompleted(address)
            prepared.add(address)
        }
    }

    fun recordReading(address: String, pct: Int, receivedAt: Long) = synchronized(writer) {
        if (pct !in 0..100) return@synchronized
        prepare(address)
        write(address) { db -> recordLocked(address, db, pct, receivedAt) }
        history.recordAt(address, pct, receivedAt)
    }

    fun record(address: String?, pct: Int) {
        if (pct !in 0..100) return
        write(address) { db -> recordLocked(address, db, pct, nowMillis()) }
    }

    private fun recordLocked(address: String?, db: SQLiteDatabase, pct: Int, event: Long) {
        val until = upperBound(event)
        val last = lastPoint(db, until)
        val previous = last?.ts ?: -1L
        val open = openStart(db, until)
        val lastEnd = latestClosed(db, until)?.endTs ?: -1L
        // 同一毫秒内仍需有序，但昨天或明天的错误系统时间不能决定今天的主键。
        val ts = maxOf(event, maxOf(previous, open, lastEnd) + 1)
        val boundary = ((pct <= LOW_PCT || pct == FULL_PCT) && open > previous) ||
            (pct == FULL_PCT && lastEnd > previous)
        if (last?.pct == pct && !boundary && ts - previous < DEDUP_MS &&
            dayOf(previous, zone) == dayOf(ts, zone)
        ) {
            if (pct != FULL_PCT) return
            // 满电去重保留最后一次。上轮终点若也为 100%，不能移动那一条。
            if (lastEnd < previous) {
                db.execSQL("UPDATE samples SET ts = ? WHERE ts = ?", arrayOf(ts, previous))
                return
            }
        }

        db.insertOrThrow("samples", null, ContentValues().apply {
            put("ts", ts)
            put("pct", pct)
        })
        if (pct == FULL_PCT && open > lastEnd) {
            sealRow(db, open, ts, manual = false)
        } else if (pct <= LOW_PCT) {
            val start = activeStart(db, address, lastEnd, open, ts - 1)
            if (start > 0) sealRow(db, start, ts, manual = false)
        }

        // 满电后若迟迟不到低电量，仍需保留起点。总量上限包括这一条。
        val anchor = fullSince(db, lastEnd, ts)
        db.execSQL(
            "DELETE FROM samples WHERE ts IN " +
                "(SELECT ts FROM samples WHERE ts != ? ORDER BY ts DESC LIMIT -1 OFFSET ?)",
            arrayOf<Any>(anchor, if (anchor > 0) MAX_POINTS - 1 else MAX_POINTS),
        )
    }

    fun recent(address: String?, days: Int): List<SamplePoint> {
        val now = nowMillis()
        val from = dayOf(now, zone).minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
        return points(address, from, upperBound(now))
    }

    fun points(address: String?, from: Long = 0, to: Long = upperBound(nowMillis())): List<SamplePoint> =
        database(address).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT ts, pct FROM samples WHERE ts BETWEEN ? AND ? ORDER BY ts",
                arrayOf(from.toString(), to.toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(SamplePoint(cursor.getLong(0), cursor.getInt(1)))
                }
            }
        }

    fun cycle(address: String?): Cycle =
        database(address).use { helper -> cycle(helper.readableDatabase, address, upperBound(nowMillis())) }

    private fun cycle(db: SQLiteDatabase, address: String?, until: Long): Cycle {
        val closed = latestClosed(db, until)
        val start = activeStart(db, address, closed?.endTs ?: -1L, openStart(db, until), until)
        return when {
            start > 0 -> Cycle(start, -1, false)
            closed != null -> Cycle(closed.startTs, closed.endTs, closed.manual)
            else -> Cycle(-1, -1, false)
        }
    }

    private fun activeStart(db: SQLiteDatabase, address: String?, lastEnd: Long, open: Long, until: Long): Long {
        if (open > lastEnd) return open
        val full = fullSince(db, lastEnd, until)
        if (full > 0) return full
        // 旧版可能仅剩秒精度日表。手动结束前的满电不能被用作下一轮起点。
        return history.lastFullBefore(address, until + 1).takeIf { it > lastEnd } ?: -1L
    }

    fun endNow(address: String?, expected: Cycle? = null): Boolean = write(address) { db ->
        val now = nowMillis()
        val until = upperBound(now)
        val cycle = cycle(db, address, until)
        if ((expected != null && cycle != expected) || cycle.startTs <= 0 || cycle.endTs > 0) return@write false
        val end = maxOf(now, maxOf(cycle.startTs, lastPoint(db, until)?.ts ?: -1L) + 1)
        sealRow(db, cycle.startTs, end, manual = true)
    }

    fun startNow(address: String?, expected: Cycle? = null): Boolean = write(address) { db ->
        val now = nowMillis()
        val until = upperBound(now)
        val cycle = cycle(db, address, until)
        if ((expected != null && cycle != expected) || (cycle.startTs > 0 && cycle.endTs <= 0)) return@write false
        val prior = maxOf(lastPoint(db, until)?.ts ?: -1L, cycle.endTs)
        val start = maxOf(now, prior + 1)
        if (hasStart(db, start)) return@write false
        db.insertOrThrow("cycles", null, ContentValues().apply {
            put("start_ts", start)
            put("end_ts", 0)
        }) > 0
    }

    fun sealCompleted(address: String?): Int = write(address) { db ->
        val until = upperBound(nowMillis())
        var lastEnd = latestClosed(db, until)?.endTs ?: -1L
        var open = openStart(db, until).takeIf { it > lastEnd } ?: -1L
        var full = -1L
        var added = 0
        // 旧日表只读一次。按时间向前推进，避免低电量连续出现时重复读取整份日表。
        val seeds = history.fullTimes(address).iterator()
        var next = if (seeds.hasNext()) seeds.next() else Long.MAX_VALUE
        var seed = -1L
        db.rawQuery(
            "SELECT ts, pct FROM samples WHERE ts BETWEEN ? AND ? ORDER BY ts",
            arrayOf(lastEnd.toString(), until.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val ts = cursor.getLong(0)
                val pct = cursor.getInt(1)
                while (next < ts) {
                    seed = next
                    next = if (seeds.hasNext()) seeds.next() else Long.MAX_VALUE
                }
                val manual = open > 0 && open < ts
                if (pct == FULL_PCT) {
                    if (manual) {
                        if (sealRow(db, open, ts, manual = false)) added++
                        lastEnd = ts
                        open = -1L
                    }
                    full = ts
                } else if (pct <= LOW_PCT && ts > lastEnd) {
                    val start = when {
                        manual -> open
                        full > 0 -> full
                        seed > lastEnd -> seed
                        else -> continue
                    }
                    if (sealRow(db, start, ts, manual = false)) added++
                    if (manual) open = -1L
                    lastEnd = ts
                    full = -1L
                }
            }
        }
        added
    }

    private fun hasStart(db: SQLiteDatabase, start: Long): Boolean =
        db.rawQuery("SELECT 1 FROM cycles WHERE start_ts = ?", arrayOf(start.toString())).use { it.moveToFirst() }

    private fun sealRow(db: SQLiteDatabase, startTs: Long, endTs: Long, manual: Boolean): Boolean {
        val values = ContentValues().apply {
            put("end_ts", endTs)
            put("manual", if (manual) 1 else 0)
        }
        // INSERT OR IGNORE 会在唯一键冲突时消耗 AUTOINCREMENT 序号。
        if (hasStart(db, startTs)) {
            return db.update("cycles", values, "start_ts = ? AND end_ts = 0", arrayOf(startTs.toString())) > 0
        }
        values.put("start_ts", startTs)
        return db.insertOrThrow("cycles", null, values) > 0
    }

    fun sealed(address: String?): List<SealedCycle> {
        val result = mutableListOf<SealedCycle>()
        database(address).use { helper ->
            helper.readableDatabase.rawQuery(
                "SELECT idx, start_ts, end_ts, manual FROM cycles WHERE end_ts > 0 ORDER BY idx ASC",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result += cursor.asCycle()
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

    /** 兼容没有设备索引的旧安装，也允许查看已经解除配对的笔。 */
    fun savedAddresses(): List<String> {
        val databases = appContext.databaseList().asSequence()
            .filter { it.startsWith("pen_battery_samples_") && it.endsWith(".db") }
            .map { it.removePrefix("pen_battery_samples_").removeSuffix(".db") }
        val prefs = appContext.dataDir.resolve("shared_prefs").list().orEmpty().asSequence()
            .filter { it.startsWith(HistoryStore.PREFS + "_") && it.endsWith(".xml") }
            .map { it.removePrefix(HistoryStore.PREFS + "_").removeSuffix(".xml") }
        return (databases + prefs).filter { it.matches(ADDRESS_SUFFIX) }
            .map { it.replace('_', ':') }.distinct().sorted().toList()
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
        synchronized(writer) {
            write(address) { db ->
                db.delete("samples", null, null)
                db.delete("cycles", null, null)
            }
            history.clear(address)
            prepared.add(address)
        }
    }

    private fun upperBound(now: Long): Long {
        val tomorrow = dayOf(now, zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return minOf(tomorrow - 1, now + 999)
    }

    private fun lastPoint(db: SQLiteDatabase, until: Long): SamplePoint? =
        db.rawQuery(
            "SELECT ts, pct FROM samples WHERE ts <= ? ORDER BY ts DESC LIMIT 1",
            arrayOf(until.toString()),
        ).use { if (it.moveToFirst()) SamplePoint(it.getLong(0), it.getInt(1)) else null }

    private fun openStart(db: SQLiteDatabase, until: Long): Long =
        db.rawQuery(
            "SELECT MAX(start_ts) FROM cycles WHERE end_ts = 0 AND start_ts <= ?",
            arrayOf(until.toString()),
        ).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L }

    private fun fullSince(db: SQLiteDatabase, lastEnd: Long, until: Long): Long =
        db.rawQuery(
            "SELECT MAX(ts) FROM samples WHERE pct = 100 AND ts BETWEEN ? AND ?",
            arrayOf(lastEnd.toString(), until.toString()),
        ).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L }

    private fun latestClosed(db: SQLiteDatabase, until: Long): SealedCycle? =
        db.rawQuery(
            "SELECT idx, start_ts, end_ts, manual FROM cycles WHERE end_ts BETWEEN 1 AND ? " +
                "ORDER BY end_ts DESC, start_ts DESC LIMIT 1",
            arrayOf(until.toString()),
        ).use { if (it.moveToFirst()) it.asCycle() else null }

    private fun Cursor.asCycle() = SealedCycle(getInt(0), getLong(1), getLong(2), getInt(3) != 0)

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
        private val writer = Any()
        private val ADDRESS_SUFFIX = Regex("[0-9A-F]{2}(_[0-9A-F]{2}){5}")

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

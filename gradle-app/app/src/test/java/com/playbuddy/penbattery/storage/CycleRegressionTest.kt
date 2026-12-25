package com.playbuddy.penbattery.storage

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.domain.HistoryAssembler
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CycleRegressionTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pen = TestFixtures.address(0x21)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val t = Instant.parse("2026-01-01T00:00:00.456Z").toEpochMilli()
    private val day = 86_400_000L
    private var now = t
    private val daily get() = HistoryStore(app, Clock.fixed(Instant.ofEpochMilli(now), zone), zone)
    private val samples get() = SampleStore(app, daily, { now }, zone)
    private fun read(offset: Long, pct: Int) {
        now = t + offset
        daily.record(pen, pct)
        samples.record(pen, pct)
    }
    private fun snapshot() = HistoryAssembler(daily, samples, zone).snapshot(pen, false)
    private fun db(): SQLiteDatabase = app.openOrCreateDatabase(SampleStore.dbName(pen), 0, null)

    @Test fun activeCycleIsIndependentOfChartWindow() {
        read(0, 100)
        read(60_000, 90)
        read(31 * day, 45)
        assertEquals(3, samples.count(pen))
        assertEquals(t, snapshot().cycle.startTs)
    }

    @Test fun manualFinishAfterAMonthRemainsFinal() {
        read(0, 100)
        read(31 * day, 45)
        now += 1000
        assertTrue(samples.endNow(pen))
        val manual = samples.sealed(pen)
        assertEquals(1, manual.size)
        assertTrue(manual.single().manual)
        read(32 * day, 9)
        val after = snapshot().sealed
        assertEquals(manual, after)
    }

    @Test fun delayedWritesKeepTheDayAndZoneAtCallbackTime() {
        val beforeMidnight = Instant.parse("2026-01-01T15:59:59.250Z").toEpochMilli()
        now = beforeMidnight + 2_000
        val store = SampleStore(app, daily, { now }, zone)
        store.recordReading(pen, 80, beforeMidnight, zone)
        store.recordReading(pen, 80, now, zone)
        assertEquals("23:59:59", daily.get(pen, "2026-01-01")?.time)
        assertEquals("00:00:01", daily.get(pen, "2026-01-02")?.time)
        assertEquals(listOf(beforeMidnight, now), store.points(pen).map { it.ts })
        store.recordReading(pen, 79, now + 1, ZoneId.of("UTC"))
        assertEquals("16:00:01", daily.get(pen, "2026-01-01")?.time)
    }

    @Test fun newestFullReadingIsTheActualStart() {
        read(0, 100)
        read(9 * 60_000L, 100)
        read(10 * 60_000L, 98)
        read(20 * 60_000L, 10)
        assertEquals(t + 9 * 60_000L, samples.sealed(pen).single().startTs)
    }

    @Test fun snapshotDoesNotConsumeUserVisibleCycleNumbers() {
        read(0, 100)
        read(60_000, 10)
        assertEquals(1, samples.sealed(pen).single().index)
        repeat(3) { assertEquals(1, snapshot().sealed.size) }
        read(120_000, 100)
        read(180_000, 9)
        assertEquals(listOf(1, 2), samples.sealed(pen).map { it.index })
    }

    @Test fun retainedSampleAndDailyHistoryAgreeAfterClockCorrection() {
        read(day, 80)
        read(0, 70)
        val s = snapshot()
        assertEquals(listOf(70), s.points.map { it.pct })
    }

    @Test fun twoOverlappingStartRequestsLeaveOnlyOneOpenCycle() {
        val barrier = CyclicBarrier(2)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val calls = (1..2).map { i ->
                pool.submit<Boolean> {
                    val store = SampleStore(app, daily, { t + i }, zone)
                    barrier.await(30, TimeUnit.SECONDS)
                    store.startNow(pen)
                }
            }
            assertEquals(1, calls.count { it.get(60, TimeUnit.SECONDS) })
            db().use { d ->
                d.rawQuery("SELECT COUNT(*) FROM cycles WHERE end_ts = 0", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals(1, it.getInt(0))
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun clearCannotRaceAnInFlightBackfill() {
        read(0, 8)
        read(60_000, 100)
        read(120_000, 9)
        db().use { it.delete("cycles", null, null) }
        val inside = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val started = CountDownLatch(1)
        val paused = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                inside.countDown()
                check(proceed.await(30, TimeUnit.SECONDS))
                return super.getSharedPreferences(name, mode)
            }
        }
        val store = SampleStore(app, HistoryStore(paused), { now }, zone)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val replay = pool.submit<Int> { store.sealCompleted(pen) }
            assertTrue(inside.await(30, TimeUnit.SECONDS))
            val clear = pool.submit {
                started.countDown()
                samples.clear(pen)
            }
            assertTrue(started.await(30, TimeUnit.SECONDS))
            assertFalse(clear.isDone)
            proceed.countDown()
            assertEquals(1, replay.get(60, TimeUnit.SECONDS))
            clear.get(60, TimeUnit.SECONDS)
            assertEquals(0, samples.sealCompleted(pen))
            assertEquals(0, samples.count(pen))
            assertEquals(0, daily.countDays(pen))
            assertTrue(samples.sealed(pen).isEmpty())
        } finally {
            proceed.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun aStaleEndRequestCannotCloseANewerCycle() {
        read(0, 100)
        val first = samples.cycle(pen)
        read(60_000, 9)
        read(120_000, 100)
        assertFalse(samples.endNow(pen, first))
        assertEquals(t + 120_000, samples.cycle(pen).startTs)
        assertEquals(-1L, samples.cycle(pen).endTs)
    }

    @Test fun retainedFullSurvivesSamplePruningAndReopen() {
        read(0, 100)
        db().use { d ->
            d.execSQL(
                "WITH RECURSIVE n(x) AS (VALUES(1) UNION ALL SELECT x+1 FROM n WHERE x < ?) " +
                    "INSERT INTO samples SELECT x + ?, 80 FROM n",
                arrayOf<Any>(SampleStore.MAX_POINTS, t),
            )
        }
        read(day * 40, 50)
        assertEquals(SampleStore.MAX_POINTS, samples.count(pen))
        assertEquals(t, samples.cycle(pen).startTs)
        read(day * 41, 9)
        assertEquals(t, samples.sealed(pen).single().startTs)
    }

    @Test fun legacyManualEndAtWholeSecondWinsOverPreciseDuplicateAnchor() {
        read(0, 100)
        db().use { it.execSQL("INSERT INTO cycles VALUES (7, ?, ?, 1)", arrayOf(t - 456, t + 1_000)) }
        read(2_000, 9)
        assertEquals(0, samples.sealCompleted(pen))
        assertEquals(7, samples.sealed(pen).single().index)
    }

    @Test fun oldOpenCycleContinuesAcrossUpgradeAndRemainsV3Readable() {
        val name = SampleStore.dbName(pen)
        db().use { d ->
            d.execSQL("CREATE TABLE samples (ts INTEGER PRIMARY KEY, pct INTEGER NOT NULL)")
            d.execSQL(
                "CREATE TABLE cycles (idx INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "start_ts INTEGER UNIQUE NOT NULL, end_ts INTEGER NOT NULL, manual INTEGER NOT NULL DEFAULT 0)",
            )
            d.execSQL("INSERT INTO cycles VALUES (7, ?, 0, 0)", arrayOf(t - 40 * day))
            d.execSQL("INSERT INTO samples VALUES (?, 80)", arrayOf(t - 10 * day))
            d.version = 3
        }
        val store = samples
        store.prepare(pen)
        assertEquals(t - 40 * day, store.cycle(pen).startTs)
        store.recordReading(pen, 9, now)
        app.openOrCreateDatabase(name, 0, null).use { d ->
            assertEquals(3, d.version)
            d.rawQuery("SELECT idx, start_ts, end_ts, manual FROM cycles", null).use {
                assertEquals(1, it.count)
                assertTrue(it.moveToFirst())
                assertEquals(7, it.getInt(0))
                assertEquals(t - 40 * day, it.getLong(1))
                assertEquals(now, it.getLong(2))
                assertEquals(0, it.getInt(3))
            }
        }
        assertEquals(2, samples.count(pen))
    }

    @Test fun legacyV3DataIsStillReadableAndDistinctFromANewPen() {
        // Control using literal 2.9 disk names and columns.
        val suffix = "_" + pen.replace(':', '_')
        app.getSharedPreferences("pen_battery_history$suffix", 0).edit()
            .putString("d:2026-01-01", "80|08:00:00|3").commit()
        app.openOrCreateDatabase("pen_battery_samples$suffix.db", 0, null).use { d ->
            d.execSQL("CREATE TABLE samples (ts INTEGER PRIMARY KEY, pct INTEGER NOT NULL)")
            d.execSQL("CREATE TABLE cycles (idx INTEGER PRIMARY KEY AUTOINCREMENT, start_ts INTEGER UNIQUE NOT NULL, end_ts INTEGER NOT NULL, manual INTEGER NOT NULL DEFAULT 0)")
            d.execSQL("INSERT INTO samples VALUES (?, 80)", arrayOf(t))
            d.execSQL("INSERT INTO cycles VALUES (7, ?, ?, 1)", arrayOf(t - 1000L, t))
            d.version = 3
        }
        assertEquals(3, daily.get(pen, "2026-01-01")?.count)
        assertEquals(1, samples.count(pen))
        assertEquals(7, snapshot().sealed.single().index)
        assertTrue(samples.sealed(pen).single().manual)
        assertEquals(0, samples.count(null))
        assertEquals(0, samples.count(TestFixtures.address(0x22)))
    }

    @Test fun countReadsForLowBatteryWithoutFullAnchor() {
        // Observational control: 30 daily keys, one day of low-level polls
        // at ten-minute intervals, no eligible 100% anchor.
        for (i in 0 until 30) {
            now = t + i * day
            daily.record(pen, if (i == 29) 8 else 50)
        }
        samples.count(pen)
        db().use { d ->
            d.beginTransaction()
            try {
                repeat(144) { i ->
                    d.execSQL("INSERT INTO samples VALUES (?, 8)", arrayOf(now - 8 * 3600_000L + i * 600_000L))
                }
                d.setTransactionSuccessful()
            } finally { d.endTransaction() }
        }
        now += day
        assertEquals(144, samples.count(pen))
        var lookups = 0
        val counted = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                ++lookups
                return super.getSharedPreferences(name, mode)
            }
        }
        val measured = SampleStore(app, HistoryStore(counted, Clock.fixed(Instant.ofEpochMilli(now), zone), zone), { now }, zone)
        assertEquals(0, measured.sealCompleted(pen))
        assertTrue("Repeated daily reads: $lookups", lookups <= 2)
    }
}

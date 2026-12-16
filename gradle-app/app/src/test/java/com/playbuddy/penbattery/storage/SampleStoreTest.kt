package com.playbuddy.penbattery.storage

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.domain.HistoryAssembler
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SampleStoreTest {
    private val first = TestFixtures.address(0x60)
    private val second = TestFixtures.address(0x70)
    private lateinit var context: Context
    private lateinit var history: HistoryStore
    private lateinit var samples: SampleStore
    private var now = 1_800_000_000_000L

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        val zone = ZoneId.systemDefault()
        val clock = Clock.fixed(java.time.Instant.ofEpochMilli(now), zone)
        history = HistoryStore(context, clock, zone)
        samples = SampleStore(context, history, { now }, zone)
    }

    @Test
    fun firstLowReadingSealsTheNewerManualCycle() {
        samples.record(first, 100)
        now += 1
        samples.record(first, 65)
        assertTrue(samples.endNow(first, 30))
        now += 1
        assertTrue(samples.startNow(first, 30))
        val start = samples.cycle(first, 30, -1).startTs
        now += 1
        samples.record(first, 10)

        val sealed = samples.sealed(first)
        assertEquals(2, sealed.size)
        assertTrue(sealed[0].manual)
        assertEquals(start, sealed[1].startTs)
        assertTrue(sealed[1].endTs > start)
        assertFalse(sealed[1].manual)
        samples.record(first, 10)
        assertEquals(sealed[1].endTs, samples.sealed(first)[1].endTs)
        assertEquals(0, samples.sealCompleted(first))
    }

    @Test
    fun duplicatePercentageIsRetainedAtCycleBoundary() {
        samples.record(first, 10)
        assertTrue(samples.startNow(first, 30))
        now += 1
        samples.record(first, 10)
        assertEquals(1, samples.sealed(first).size)

        now += 1
        samples.record(first, 100)
        assertTrue(samples.endNow(first, 30))
        now += 1
        samples.record(first, 100)
        val next = samples.cycle(first, 30, -1)
        assertTrue(next.startTs > samples.sealed(first)[1].endTs)
        assertEquals(-1L, next.endTs)
    }

    @Test
    fun eachPenAndLegacyHistoryOwnSeparateData() {
        history.record(null, 83)
        samples.record(null, 83)
        history.record(first, 100)
        samples.record(first, 100)
        history.record(second, 10)
        samples.record(second, 10)

        val today = history.lastDays(1).first()
        assertEquals(83, history.get(null, today)?.pct)
        assertEquals(100, history.get(first, today)?.pct)
        assertEquals(10, history.get(second, today)?.pct)
        assertTrue(samples.hasLegacyData())
        assertEquals(-1L, samples.cycle(second, 30, -1).startTs)
        assertTrue(samples.sealed(second).isEmpty())

        samples.clear(second)
        history.clear(second)
        assertEquals(1, samples.count(first))
        assertEquals(1, samples.count(null))
        assertEquals(0, history.countDays(second))
        assertEquals(1, history.countDays(first))
    }

    @Test
    fun upgradesV1WithoutDroppingLegacyPoints() {
        val dbNow = now
        legacyDatabase(1).use { db ->
            db.execSQL("INSERT INTO samples VALUES (?, 100), (?, 10)", arrayOf(dbNow - 100L, dbNow))
        }

        assertEquals(1, samples.sealCompleted(null))
        assertEquals(2, samples.count(null))
        assertEquals(dbNow, samples.sealed(null)[0].endTs)
        assertTrue(samples.sealed(first).isEmpty())
    }

    @Test
    fun upgradesV2AndKeepsCycleIdsAndEndpoints() {
        val dbNow = now
        legacyDatabase(2).use { db ->
            db.execSQL("INSERT INTO cycles VALUES (7, ?, ?)", arrayOf(dbNow - 100L, dbNow))
        }

        val cycle = samples.sealed(null)[0]
        assertEquals(7, cycle.index)
        assertEquals(dbNow - 100L, cycle.startTs)
        assertEquals(dbNow, cycle.endTs)
        assertFalse(cycle.manual)
    }

    @Test
    fun trendLeavesGapBetweenNonconsecutiveDays() {
        val zone = ZoneId.systemDefault()
        val firstDay = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(now), zone).minusDays(5)
        val data = listOf(point(firstDay, zone), point(firstDay.plusDays(1), zone), point(firstDay.plusDays(4), zone))
        assertEquals(
            listOf(data.subList(0, 2), data.subList(2, 3)),
            HistoryAssembler.trendSegments(data, zone),
        )
    }

    @Test
    fun csvKeepsUtf8BomHeaderAndDailyFields() {
        history.record(first, 77)
        val csv = history.csv(first, "Date,Battery %,Last reading,Reads")
        assertTrue(csv.startsWith("\uFEFFDate,Battery %,Last reading,Reads\r\n"))
        assertTrue(csv.contains(",77,"))
        assertTrue(csv.endsWith("\r\n"))
    }

    private fun legacyDatabase(version: Int): SQLiteDatabase {
        val db = context.openOrCreateDatabase(SampleStore.dbName(null), Context.MODE_PRIVATE, null)
        db.execSQL("CREATE TABLE samples (ts INTEGER PRIMARY KEY, pct INTEGER NOT NULL)")
        if (version == 2) {
            db.execSQL(
                "CREATE TABLE cycles (idx INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "start_ts INTEGER UNIQUE NOT NULL, end_ts INTEGER NOT NULL)",
            )
        }
        db.version = version
        return db
    }

    private fun point(date: LocalDate, zone: ZoneId): SamplePoint =
        SamplePoint(date.atStartOfDay(zone).toInstant().toEpochMilli(), 80)
}

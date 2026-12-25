package com.playbuddy.penbattery.domain

import android.app.Application
import android.content.Context
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.SampleStore
import com.playbuddy.penbattery.storage.dayOf
import java.time.Clock
import java.time.Instant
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
class HistoryAssemblerTest {
    private val address = TestFixtures.address(0x60)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val startDay = LocalDate.of(2026, 12, 10)
    private lateinit var context: Context
    private lateinit var history: HistoryStore
    private lateinit var samples: SampleStore

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        history = HistoryStore(context, Clock.fixed(at(3, 8), zone), zone)
        samples = SampleStore(context, history, { at(3, 8).toEpochMilli() }, zone)
    }

    @Test
    fun sealedCycleGroupsDaysFromNewestToOldestAndRecentRowsStartAfterBoundary() {
        record(day = 0, pct = 100, hour = 8)
        record(day = 1, pct = 80, hour = 8)
        record(day = 2, pct = 10, hour = 8)
        record(day = 3, pct = 100, hour = 8)

        val snapshot = HistoryAssembler(history, samples, zone).snapshot(
            address, requestedLegacy = false, expanded = setOf(samples.sealed(address).single().index),
        )

        assertEquals(1, snapshot.sealed.size)
        assertEquals(1, snapshot.groups.size)
        assertTrue(snapshot.groups[0].cycle.endTs > snapshot.groups[0].cycle.startTs)
        assertEquals(3, snapshot.groups[0].days.size)
        assertEquals(startDay.plusDays(2).toString(), snapshot.groups[0].days.first().date)
        assertEquals(startDay.toString(), snapshot.groups[0].days.last().date)
        assertEquals(10, snapshot.groups[0].days.first().record?.pct)
        assertEquals(100, snapshot.groups[0].days.last().record?.pct)

        assertEquals(startDay.plusDays(3).toString(), snapshot.recentDays.first().date)
        assertEquals(100, snapshot.recentDays.first().record?.pct)
        assertFalse(snapshot.recentDays.any { it.date == startDay.plusDays(2).toString() })
    }

    @Test
    fun daysBeforeAndBetweenCyclesRemainVisibleAndExportable() {
        record(0, 70, 8)
        record(1, 100, 8)
        record(1, 10, 9)
        record(2, 40, 8)
        record(3, 100, 6)
        record(3, 9, 7)
        val assembler = HistoryAssembler(history, samples, zone)
        val snapshot = assembler.snapshot(address, false)
        assertEquals(listOf(40, 70), snapshot.recentDays.mapNotNull { it.record?.pct })
        assertEquals(4, snapshot.points.size)
        assertEquals(4, assembler.export(address, "header").rows)
    }

    @Test
    fun detailsInterleaveDaysAndCyclesWithoutDuplicateBoundaryRow() {
        record(0, 70, 8)
        record(1, 100, 8)
        record(1, 10, 9)
        record(2, 40, 8)
        record(3, 100, 6)
        record(3, 9, 7)

        val snapshot = HistoryAssembler(history, samples, zone).snapshot(address, false)
        val rendered = snapshot.details.map { detail ->
            when (detail) {
                is HistoryDetail.Day -> "day:${detail.day.date}:${detail.day.record?.pct}"
                is HistoryDetail.Cycle -> {
                    val date = Instant.ofEpochMilli(detail.group.cycle.endTs).atZone(zone).toLocalDate()
                    "cycle:$date"
                }
            }
        }

        assertEquals(
            listOf(
                "cycle:2026-12-13",
                "day:2026-12-12:40",
                "cycle:2026-12-11",
                "day:2026-12-10:70",
            ),
            rendered,
        )
        assertFalse(
            snapshot.details.any {
                it is HistoryDetail.Day &&
                    it.day.date == startDay.plusDays(3).toString() &&
                    it.day.record == null
            },
        )
    }

    @Test
    fun clockRollbackHidesFutureRowsFromSnapshotAndExport() {
        val today = at(0, 8)
        val tomorrow = at(1, 8)
        val futureHistory = HistoryStore(context, Clock.fixed(tomorrow, zone), zone)
        val futureSamples = SampleStore(context, futureHistory, { tomorrow.toEpochMilli() }, zone)
        futureHistory.record(address, 80)
        futureSamples.record(address, 80)

        val currentHistory = HistoryStore(context, Clock.fixed(today, zone), zone)
        val currentSamples = SampleStore(context, currentHistory, { today.toEpochMilli() }, zone)
        currentSamples.recordReading(address, 70, today.toEpochMilli(), zone)

        val assembler = HistoryAssembler(currentHistory, currentSamples, zone)
        val snapshot = assembler.snapshot(address, false)

        assertEquals(listOf(70), snapshot.points.map { it.pct })
        assertEquals(1, assembler.export(address, "header").rows)
        assertFalse(
            snapshot.details.any {
                when (it) {
                    is HistoryDetail.Day -> it.day.date > startDay.toString()
                    is HistoryDetail.Cycle -> dayOf(it.group.cycle.endTs, zone).toString() > startDay.toString()
                }
            },
        )
    }

    @Test
    fun fullDayCountsAreNotReplacedByDeduplicatedSamples() {
        record(0, 100, 8)
        repeat(3) { record(1, 50, 8) }
        record(2, 10, 8)
        val assembler = HistoryAssembler(history, samples, zone)
        val cycle = samples.sealed(address).single()
        val rows = assembler.snapshot(address, false, setOf(cycle.index)).groups.single().days
        val wholeDay = rows.single { it.date == startDay.plusDays(1).toString() }.record!!
        assertEquals(3, wholeDay.count)
        assertTrue(wholeDay.countExact)
        assertTrue(assembler.export(address, "header").csv.contains("50,08:00:00,3\r\n"))
    }

    @Test
    fun sameDayPartialCycleDoesNotClaimTheWholeDailyCount() {
        record(0, 100, 8)
        record(0, 10, 9)
        record(0, 30, 10)
        val assembler = HistoryAssembler(history, samples, zone)
        val snapshot = assembler.snapshot(address, false, setOf(samples.sealed(address).single().index))
        val before = snapshot.groups.single().days.single().record!!
        val after = snapshot.recentDays.single { it.record != null }.record!!
        assertEquals(2, before.count)
        assertEquals(1, after.count)
        assertFalse(before.countExact)
        assertFalse(after.countExact)
        assertTrue(assembler.export(address, "header").csv.contains("30,10:00:00,3"))
    }

    @Test
    fun sqliteOnlyV1DaysAppearInDetailAndCsvWithUnknownReadCount() {
        context.openOrCreateDatabase(SampleStore.dbName(null), 0, null).use { db ->
            db.execSQL("CREATE TABLE samples (ts INTEGER PRIMARY KEY, pct INTEGER NOT NULL)")
            db.execSQL(
                "INSERT INTO samples VALUES (?, 100), (?, 10)",
                arrayOf(at(1, 8).toEpochMilli(), at(2, 8).toEpochMilli()),
            )
            db.version = 1
        }
        val assembler = HistoryAssembler(history, samples, zone)
        samples.prepare(null)
        val snap = assembler.snapshot(address, true, setOf(samples.sealed(null).single().index))
        assertEquals(2, snap.points.size)
        assertTrue(snap.showLegacy)
        assertEquals(2, snap.groups.single().days.count { it.record != null })
        assertTrue(assembler.snapshot(null, false).showLegacy)
        val exported = assembler.export(snap.displayAddress, "date,pct,time,reads")
        assertEquals(2, exported.rows)
        assertEquals(
            "\uFEFFdate,pct,time,reads\r\n2026-12-11,100,08:00:00,\r\n2026-12-12,10,08:00:00,\r\n",
            exported.csv,
        )
        assertEquals(0, assembler.export(address, "header").rows)
    }

    @Test
    fun onlyExpandedGroupsBuildDaysAndDisplayNumbersIgnoreLegacyIdGaps() {
        samples.count(address)
        context.openOrCreateDatabase(SampleStore.dbName(address), 0, null).use { db ->
            db.beginTransaction()
            try {
                for (i in 0 until 180) {
                    val ts = at(-i, 8).toEpochMilli()
                    db.execSQL("INSERT INTO cycles VALUES (?, ?, ?, 0)", arrayOf<Any>(200 - i, ts, ts + 1_000))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        val assembler = HistoryAssembler(history, samples, zone)
        val collapsed = assembler.snapshot(address, false)
        assertTrue(collapsed.groups.all { it.days.isEmpty() })
        assertEquals(180, collapsed.groups.first().number)
        val expanded = assembler.snapshot(address, false, setOf(200))
        assertEquals(1, expanded.groups.sumOf { it.days.size })
        assertEquals(200, expanded.groups.first().cycle.index)
        assertEquals(1, expanded.groups.last().number)
        assertEquals(collapsed.sealed, expanded.sealed)
    }

    private fun record(day: Int, pct: Int, hour: Int) {
        val instant = at(day, hour)
        val dayClock = Clock.fixed(instant, zone)
        HistoryStore(context, dayClock, zone).record(address, pct)
        val sampleStore = SampleStore(context, history, { instant.toEpochMilli() }, zone)
        sampleStore.record(address, pct)
    }

    private fun at(day: Int, hour: Int): Instant =
        startDay.plusDays(day.toLong()).atTime(hour, 0).atZone(zone).toInstant()
}

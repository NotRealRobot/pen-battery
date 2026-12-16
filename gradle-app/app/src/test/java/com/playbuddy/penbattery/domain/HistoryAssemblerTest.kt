package com.playbuddy.penbattery.domain

import android.app.Application
import android.content.Context
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.SampleStore
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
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

        val snapshot = HistoryAssembler(history, samples, zone).snapshot(address, requestedLegacy = false)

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
        val boundaryDay = snapshot.recentDays.first { it.date == startDay.plusDays(2).toString() }
        assertEquals(null, boundaryDay.record)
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

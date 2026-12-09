package com.playbuddy.penbattery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.SQLiteMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
public class SamplesTest {
    private static final String FIRST = Fixtures.address(0x60);
    private static final String SECOND = Fixtures.address(0x70);
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
    }

    @Test public void firstLowReadingSealsTheNewerManualCycle() {
        Samples.record(context, FIRST, 100);
        Samples.record(context, FIRST, 65);
        assertTrue(Samples.endNow(context, FIRST, 30));
        assertTrue(Samples.startNow(context, FIRST, 30));
        long start = Samples.cycle(context, FIRST, 30, -1).startTs;

        Samples.record(context, FIRST, 10);

        List<Samples.Sealed> sealed = Samples.sealed(context, FIRST);
        assertEquals(2, sealed.size());
        assertTrue(sealed.get(0).manual);
        assertEquals(start, sealed.get(1).startTs);
        assertTrue(sealed.get(1).endTs > start);
        assertFalse(sealed.get(1).manual);
        Samples.record(context, FIRST, 10);
        assertEquals(sealed.get(1).endTs, Samples.sealed(context, FIRST).get(1).endTs);
        assertEquals(0, Samples.sealCompleted(context, FIRST));
    }

    @Test public void duplicatePercentageIsRetainedWhenItClosesOrStartsACycle() {
        Samples.record(context, FIRST, 10);
        assertTrue(Samples.startNow(context, FIRST, 30));
        Samples.record(context, FIRST, 10);
        assertEquals(1, Samples.sealed(context, FIRST).size());

        Samples.record(context, FIRST, 100);
        assertTrue(Samples.endNow(context, FIRST, 30));
        Samples.record(context, FIRST, 100);
        Samples.Cycle next = Samples.cycle(context, FIRST, 30, -1);
        assertTrue(next.startTs > Samples.sealed(context, FIRST).get(1).endTs);
        assertEquals(-1, next.endTs);
    }

    @Test public void eachPenAndTheLegacyHistoryHasItsOwnData() {
        History.record(context, null, 83);
        Samples.record(context, null, 83);
        History.record(context, FIRST, 100);
        Samples.record(context, FIRST, 100);
        History.record(context, SECOND, 10);
        Samples.record(context, SECOND, 10);

        String today = History.lastDays(1)[0];
        assertEquals(83, History.get(context, null, today).pct);
        assertEquals(100, History.get(context, FIRST, today).pct);
        assertEquals(10, History.get(context, SECOND, today).pct);
        assertTrue(Samples.hasLegacyData(context));
        assertEquals(-1, Samples.cycle(context, SECOND, 30, -1).startTs);
        assertTrue(Samples.sealed(context, SECOND).isEmpty());

        Samples.clear(context, SECOND);
        History.clear(context, SECOND);
        assertEquals(1, Samples.count(context, FIRST));
        assertEquals(1, Samples.count(context, null));
        assertEquals(0, History.countDays(context, SECOND));
        assertEquals(1, History.countDays(context, FIRST));
    }

    @Test public void upgradesV1WithoutDroppingLegacyPoints() {
        long now = System.currentTimeMillis();
        try (SQLiteDatabase db = legacyDatabase(1)) {
            db.execSQL("INSERT INTO samples VALUES (?, 100), (?, 10)", new Object[]{now - 100L, now});
        }

        assertEquals(1, Samples.sealCompleted(context, null));
        assertEquals(2, Samples.count(context, null));
        assertEquals(now, Samples.sealed(context, null).get(0).endTs);
        assertTrue(Samples.sealed(context, FIRST).isEmpty());
    }

    @Test public void upgradesV2AndKeepsCycleIdsAndEndpoints() {
        long now = System.currentTimeMillis();
        try (SQLiteDatabase db = legacyDatabase(2)) {
            db.execSQL("INSERT INTO cycles VALUES (7, ?, ?)", new Object[]{now - 100L, now});
        }

        Samples.Sealed cycle = Samples.sealed(context, null).get(0);
        assertEquals(7, cycle.idx);
        assertEquals(now - 100L, cycle.startTs);
        assertEquals(now, cycle.endTs);
        assertFalse(cycle.manual);
    }

    @Test public void trendLeavesAGapBetweenNonconsecutiveDays() {
        LocalDate firstDay = LocalDate.now().minusDays(5);
        List<Samples.Point> data = List.of(point(firstDay), point(firstDay.plusDays(1)),
                point(firstDay.plusDays(4)));
        assertEquals(List.of(data.subList(0, 2), data.subList(2, 3)), HistoryFragment.trendSegments(data));
    }

    private SQLiteDatabase legacyDatabase(int version) {
        SQLiteDatabase db = context.openOrCreateDatabase(Samples.dbName(null), Context.MODE_PRIVATE, null);
        db.execSQL("CREATE TABLE samples (ts INTEGER PRIMARY KEY, pct INTEGER NOT NULL)");
        if (version == 2) {
            db.execSQL("CREATE TABLE cycles (idx INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " start_ts INTEGER UNIQUE NOT NULL, end_ts INTEGER NOT NULL)");
        }
        db.setVersion(version);
        return db;
    }

    private Samples.Point point(LocalDate date) {
        return new Samples.Point(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), 80);
    }
}

import com.vpntime.app.data.IntervalUtils;
import com.vpntime.app.data.Session;
import com.vpntime.app.data.Stats;
import com.vpntime.app.util.Formats;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/** Plain-JVM tests for the time/statistics logic (no Android runtime needed). */
public final class LogicTest {

    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));

        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, 6, 15, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        long now = c.getTimeInMillis();

        check("2026-12-06 is Sunday", c.get(Calendar.DAY_OF_WEEK), Calendar.SUNDAY);
        check("week starts Monday 2026-11-30", Formats.weekStart(now), day(2026, 10, 30, 0, 0));
        check("today starts 2026-12-06", Formats.dayStart(now, 0), day(2026, 11, 6, 0, 0));
        check("yesterday starts 2026-12-05", Formats.dayStart(now, -1), day(2026, 11, 5, 0, 0));

        check("hhmmss", Formats.hhmmss(3_661_000L), "01:01:01");
        check("compact zero", Formats.compact(0), "0 分钟");
        check("compact 30s", Formats.compact(30_000L), "不到 1 分钟");
        check("compact 2h14m", Formats.compact((2 * 60 + 14) * 60_000L), "2 小时 14 分");
        check("compactShort 2h14m", Formats.compactShort((2 * 60 + 14) * 60_000L), "2h14m");

        List<long[]> merged = new ArrayList<>();
        merged.add(new long[]{0, 10});
        merged.add(new long[]{5, 15});
        merged.add(new long[]{20, 30});
        check("merge overlapping + gap", IntervalUtils.mergedTotal(merged), 25);

        List<long[]> touching = new ArrayList<>();
        touching.add(new long[]{0, 10});
        touching.add(new long[]{10, 20});
        check("merge touching", IntervalUtils.mergedTotal(touching), 20);

        List<Session> sessions = new ArrayList<>();
        sessions.add(new Session(1, day(2026, 11, 6, 10, 0), day(2026, 11, 6, 11, 0),
                "auto", "", day(2026, 11, 6, 11, 0)));
        sessions.add(new Session(2, day(2026, 11, 6, 10, 30), day(2026, 11, 6, 11, 30),
                "auto", "", day(2026, 11, 6, 11, 30)));
        sessions.add(new Session(3, day(2026, 11, 6, 14, 0), day(2026, 11, 6, 14, 20),
                "manual", "test", day(2026, 11, 6, 14, 20)));
        sessions.add(new Session(4, day(2026, 11, 5, 23, 0), day(2026, 11, 5, 23, 30),
                "auto", "", day(2026, 11, 5, 23, 30)));
        sessions.add(new Session(5, day(2026, 11, 6, 14, 30), 0,
                "auto", "", day(2026, 11, 6, 15, 0)));

        Stats stats = Stats.compute(sessions, now);
        check("today merged minutes", stats.todayMs / 60_000L, 140);
        check("today session count", stats.todayCount, 4);
        check("week minutes", stats.weekMs / 60_000L, 170);
        check("week session count", stats.weekCount, 5);
        check("total minutes", stats.totalMs / 60_000L, 170);
        check("chart yesterday minutes", stats.days[5] / 60_000L, 30);
        check("chart today minutes", stats.days[6] / 60_000L, 140);

        sessions.add(new Session(6, day(2026, 11, 6, 10, 30), day(2026, 11, 6, 10, 45),
                "manual", "overlap", day(2026, 11, 6, 10, 45)));
        Stats overlap = Stats.compute(sessions, now);
        check("overlap is de-duplicated", overlap.todayMs / 60_000L, 140);
        check("overlap still counts a session", overlap.todayCount, 5);

        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static long day(int year, int month0, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(year, month0, day, hour, minute, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static void check(String name, long actual, long expected) {
        if (actual == expected) {
            passed++;
            System.out.println("PASS " + name + " = " + actual);
        } else {
            failed++;
            System.out.println("FAIL " + name + " expected " + expected + " but was " + actual);
        }
    }

    private static void check(String name, String actual, String expected) {
        if (expected.equals(actual)) {
            passed++;
            System.out.println("PASS " + name + " = " + actual);
        } else {
            failed++;
            System.out.println("FAIL " + name + " expected " + expected + " but was " + actual);
        }
    }
}

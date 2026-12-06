package com.vpntime.app.data;

import com.vpntime.app.util.Formats;

import java.util.List;

/** Snapshot of all dashboard numbers. */
public final class Stats {
    public long todayMs;
    public long weekMs;
    public long monthMs;
    public long totalMs;

    public int todayCount;
    public int weekCount;
    public int monthCount;
    public int totalCount;

    public long[] days = new long[7];
    public String[] labels = new String[7];

    public static Stats compute(List<Session> sessions, long now) {
        Stats out = new Stats();
        long today = Formats.dayStart(now, 0);
        long week = Formats.weekStart(now);
        long month = Formats.monthStart(now);
        long end = now + 1;

        out.todayMs = IntervalUtils.mergedTotal(sessions, today, end, now);
        out.weekMs = IntervalUtils.mergedTotal(sessions, week, end, now);
        out.monthMs = IntervalUtils.mergedTotal(sessions, month, end, now);
        out.totalMs = IntervalUtils.mergedTotal(sessions, 0, end, now);

        out.todayCount = IntervalUtils.countOverlapping(sessions, today, end, now);
        out.weekCount = IntervalUtils.countOverlapping(sessions, week, end, now);
        out.monthCount = IntervalUtils.countOverlapping(sessions, month, end, now);
        out.totalCount = IntervalUtils.countOverlapping(sessions, 0, end, now);

        out.labels = Formats.last7Labels(now);
        for (int i = 0; i < 7; i++) {
            long from = Formats.dayStart(now, i - 6);
            long to = Math.min(end, Formats.dayStart(now, i - 5));
            out.days[i] = IntervalUtils.mergedTotal(sessions, from, to, now);
        }
        return out;
    }
}

package com.vpntime.app.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Interval helpers. Overlapping sessions (auto + manual backfill) are merged once. */
public final class IntervalUtils {

    private IntervalUtils() {
    }

    public static long mergedTotal(List<Session> sessions, long from, long to, long now) {
        if (from >= to) return 0;
        ArrayList<long[]> clipped = new ArrayList<>();
        for (Session s : sessions) {
            long start = Math.max(from, s.startMs);
            long end = Math.min(to, s.effectiveEnd(now));
            if (end > start) clipped.add(new long[]{start, end});
        }
        return mergedTotal(clipped);
    }

    public static long mergedTotal(List<long[]> intervals) {
        if (intervals == null || intervals.isEmpty()) return 0;
        ArrayList<long[]> sorted = new ArrayList<>(intervals);
        Collections.sort(sorted, new Comparator<long[]>() {
            @Override
            public int compare(long[] a, long[] b) {
                return Long.compare(a[0], b[0]);
            }
        });
        long total = 0;
        long curStart = sorted.get(0)[0];
        long curEnd = sorted.get(0)[1];
        for (int i = 1; i < sorted.size(); i++) {
            long s = sorted.get(i)[0];
            long e = sorted.get(i)[1];
            if (s <= curEnd) {
                if (e > curEnd) curEnd = e;
            } else {
                total += Math.max(0, curEnd - curStart);
                curStart = s;
                curEnd = e;
            }
        }
        total += Math.max(0, curEnd - curStart);
        return total;
    }

    public static int countOverlapping(List<Session> sessions, long from, long to, long now) {
        int count = 0;
        for (Session s : sessions) {
            if (s.startMs < to && s.effectiveEnd(now) > from) count++;
        }
        return count;
    }
}

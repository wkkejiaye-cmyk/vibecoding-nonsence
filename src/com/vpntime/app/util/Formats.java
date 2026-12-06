package com.vpntime.app.util;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Pure-Java formatting and calendar helpers (no Android dependencies). */
public final class Formats {

    private static final String[] WEEK_CN = {"", "周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    private Formats() {
    }

    /** 01:23:45, hours are not capped at 24. */
    public static String hhmmss(long ms) {
        if (ms < 0) ms = 0;
        long totalSeconds = ms / 1000;
        long h = totalSeconds / 3600;
        long m = (totalSeconds % 3600) / 60;
        long s = totalSeconds % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s);
    }

    public static String clock(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    /** 2 小时 14 分 / 14 分钟 / 不到 1 分钟 */
    public static String compact(long ms) {
        if (ms <= 0) return "0 分钟";
        if (ms < 60_000L) return "不到 1 分钟";
        long minutes = ms / 60_000L;
        if (minutes < 60) return minutes + " 分钟";
        long h = minutes / 60;
        long m = minutes % 60;
        if (m == 0) return h + " 小时";
        return h + " 小时 " + m + " 分";
    }

    /** 2h14m / 14m / 0m — for narrow stat cards. */
    public static String compactShort(long ms) {
        long minutes = Math.max(0, ms) / 60_000L;
        if (minutes < 60) return minutes + "m";
        long h = minutes / 60;
        long m = minutes % 60;
        if (m == 0) return h + "h";
        return h + "h" + m + "m";
    }

    public static String durationDetail(long ms) {
        if (ms < 60_000L) return Math.max(0, ms / 1000) + " 秒";
        long minutes = ms / 60_000L;
        if (minutes < 60) return minutes + " 分钟";
        long h = minutes / 60;
        long m = minutes % 60;
        return m == 0 ? h + " 小时" : h + " 小时 " + m + " 分钟";
    }

    public static String weekdayCN(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return WEEK_CN[c.get(Calendar.DAY_OF_WEEK)];
    }

    /** 12月6日 周六 (year is omitted in the current year). */
    public static String dateCN(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        Calendar now = Calendar.getInstance();
        String base = (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日";
        if (c.get(Calendar.YEAR) != now.get(Calendar.YEAR)) {
            base = c.get(Calendar.YEAR) + "年" + base;
        }
        return base + " " + WEEK_CN[c.get(Calendar.DAY_OF_WEEK)];
    }

    public static String dateFull(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) + "年" + (c.get(Calendar.MONTH) + 1) + "月"
                + c.get(Calendar.DAY_OF_MONTH) + "日 " + WEEK_CN[c.get(Calendar.DAY_OF_WEEK)];
    }

    public static String relativeDay(long ms, long now) {
        long d0 = dayStart(now, 0);
        long d1 = dayStart(now, -1);
        if (ms >= d0) return "今天";
        if (ms >= d1) return "昨天";
        return dateCN(ms);
    }

    public static String iso(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ms));
    }

    /** Start of the local day containing {@code now}, shifted by offsetDays. */
    public static long dayStart(long now, int offsetDays) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, offsetDays);
        return c.getTimeInMillis();
    }

    /** Monday 00:00 of the current week. */
    public static long weekStart(long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        int dow = c.get(Calendar.DAY_OF_WEEK); // Sunday=1 ... Saturday=7
        int daysBack = (dow + 5) % 7;          // Monday=0 ... Sunday=6
        return dayStart(now, -daysBack);
    }

    public static long monthStart(long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Labels for the last seven days, oldest first. */
    public static String[] last7Labels(long now) {
        String[] labels = new String[7];
        for (int i = 0; i < 7; i++) {
            long day = dayStart(now, i - 6);
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(day);
            if (i == 6) {
                labels[i] = "今天";
            } else {
                labels[i] = (c.get(Calendar.MONTH) + 1) + "/" + c.get(Calendar.DAY_OF_MONTH);
            }
        }
        return labels;
    }

    public static String csvEscape(String raw) {
        if (raw == null) return "";
        String v = raw.replace("\"", "\"\"");
        return "\"" + v + "\"";
    }
}

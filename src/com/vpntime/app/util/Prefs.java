package com.vpntime.app.util;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private static final String NAME = "vpn_time_prefs";
    private static final String KEY_MONITORING = "monitoring_enabled";
    private static final String KEY_FIRST_RUN = "first_run_done";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean isMonitoringEnabled(Context c) {
        return sp(c).getBoolean(KEY_MONITORING, true);
    }

    public static void setMonitoringEnabled(Context c, boolean enabled) {
        sp(c).edit().putBoolean(KEY_MONITORING, enabled).apply();
    }

    public static boolean isFirstRun(Context c) {
        return !sp(c).getBoolean(KEY_FIRST_RUN, false);
    }

    public static void setFirstRunDone(Context c) {
        sp(c).edit().putBoolean(KEY_FIRST_RUN, true).apply();
    }
}

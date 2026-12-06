package com.vpntime.app.monitor;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class MonitorController {

    public static final String ACTION_START = "com.vpntime.app.action.START";
    public static final String ACTION_STOP = "com.vpntime.app.action.STOP";
    public static final String ACTION_CHECK = "com.vpntime.app.action.CHECK";
    public static final String EXTRA_OPEN_ADD = "open_add";

    private MonitorController() {
    }

    public static void start(Context context) {
        Intent i = new Intent(context, VpnMonitorService.class).setAction(ACTION_START);
        startServiceSafely(context, i);
    }

    public static void checkNow(Context context) {
        Intent i = new Intent(context, VpnMonitorService.class).setAction(ACTION_CHECK);
        startServiceSafely(context, i);
    }

    public static void stop(Context context) {
        Intent i = new Intent(context, VpnMonitorService.class).setAction(ACTION_STOP);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i);
            } else {
                context.startService(i);
            }
        } catch (Exception ignored) {
            // Fall back to a plain stop; the open session will be reconciled next launch.
            context.stopService(new Intent(context, VpnMonitorService.class));
        }
    }

    public static void ensureRunning(Context context) {
        if (!com.vpntime.app.util.Prefs.isMonitoringEnabled(context)) return;
        start(context);
    }

    private static void startServiceSafely(Context context, Intent intent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {
            // Android 12+ can reject a background FGS start. The next app open retries.
            try {
                context.startService(intent);
            } catch (Exception ignored2) {
            }
        }
    }
}

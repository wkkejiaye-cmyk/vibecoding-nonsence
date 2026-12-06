package com.vpntime.app.util;

import android.content.Context;

import com.vpntime.app.data.Session;
import com.vpntime.app.data.SessionStore;

/** Last snapshot written by the foreground service, for cheap UI reads. */
public final class MonitorState {
    private static volatile boolean vpnActive;
    private static volatile long sessionStart;
    private static volatile long updatedAt;
    private static volatile boolean serviceRunning;

    private MonitorState() {
    }

    public static void update(boolean active, long start, boolean running) {
        vpnActive = active;
        sessionStart = start;
        serviceRunning = running;
        updatedAt = System.currentTimeMillis();
    }

    public static boolean isVpnActive() {
        return vpnActive;
    }

    public static long sessionStart() {
        return sessionStart;
    }

    public static boolean isServiceRunning() {
        return serviceRunning;
    }

    public static boolean isFresh() {
        return System.currentTimeMillis() - updatedAt < 15_000L;
    }

    public static void refreshFromStore(Context context) {
        Session open = SessionStore.get(context).getOpen();
        long start = open == null ? 0 : open.startMs;
        update(VpnStatus.isVpnActive(context), start, serviceRunning);
    }
}

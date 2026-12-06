package com.vpntime.app.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.vpntime.app.MainActivity;
import com.vpntime.app.R;
import com.vpntime.app.data.Session;
import com.vpntime.app.data.SessionStore;
import com.vpntime.app.data.Stats;
import com.vpntime.app.util.Formats;
import com.vpntime.app.util.MonitorState;
import com.vpntime.app.util.VpnStatus;

/**
 * Persistent foreground service. It reacts to VPN network callbacks immediately and also
 * polls every few seconds as a safety net for OEMs that drop callbacks.
 */
public final class VpnMonitorService extends Service {

    private static final String TAG = "VpnMonitorService";
    private static final String CHANNEL_ID = "vpn_monitor";
    private static final int NOTIF_ID = 4101;
    private static final long POLL_MS = 5_000L;
    private static final long HEARTBEAT_MS = 30_000L;
    private static final long NOTIF_REFRESH_MS = 30_000L;
    private static final long MAX_RESTART_GAP_MS = 5L * 60 * 1000;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            safeReconcile(false);
            schedulePoll();
        }
    };

    private final Runnable checkRunnable = new Runnable() {
        @Override
        public void run() {
            safeReconcile(false);
            schedulePoll();
        }
    };

    private HandlerThread worker;
    private Handler handler;
    private ConnectivityManager connectivityManager;
    private SessionStore store;
    private ConnectivityManager.NetworkCallback networkCallback;

    private final Object stateLock = new Object();
    private boolean firstCheck = true;
    private boolean foregroundStarted;
    private volatile boolean stopping;
    private boolean lastActive;
    private long lastNotifAt;
    private boolean lastNotifActive;
    private long lastNotifStart;

    @Override
    public void onCreate() {
        super.onCreate();
        store = SessionStore.get(this);
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        createChannel();
        if (!startInForeground()) {
            stopSelf();
            return;
        }

        worker = new HandlerThread("vpn-time-monitor");
        worker.start();
        handler = new Handler(worker.getLooper());
        registerNetworkCallback();
        handler.post(new Runnable() {
            @Override
            public void run() {
                safeReconcile(true);
                schedulePoll();
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!foregroundStarted) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent == null ? null : intent.getAction();
        if (MonitorController.ACTION_STOP.equals(action)) {
            stopMonitoring();
            return START_NOT_STICKY;
        }
        if (handler != null) {
            handler.removeCallbacks(checkRunnable);
            handler.post(checkRunnable);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
        }
        if (worker != null) worker.quitSafely();
        MonitorState.update(lastActive, 0, false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopMonitoring() {
        if (handler != null) handler.removeCallbacksAndMessages(null);
        synchronized (stateLock) {
            stopping = true;
            try {
                store.closeOpen(System.currentTimeMillis());
            } catch (Exception e) {
                Log.w(TAG, "unable to close the open session", e);
            }
        }
        MonitorState.update(false, 0, false);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void safeReconcile(boolean startup) {
        try {
            reconcile(startup);
        } catch (Exception e) {
            Log.e(TAG, "reconcile failed", e);
        }
    }

    private void reconcile(boolean startup) {
        synchronized (stateLock) {
            if (stopping) return;

            boolean active;
            long now = System.currentTimeMillis();
            active = VpnStatus.isVpnActive(this);

            Session open = store.getOpen();
            boolean changed = false;

            if (open != null) {
                long last = open.lastSeenMs > 0 ? open.lastSeenMs : open.startMs;
                long gap = now - last;
                if (active) {
                    if (gap > MAX_RESTART_GAP_MS) {
                        // The process was gone for a long time. Don't claim the whole gap.
                        store.closeOpen(last);
                        store.startAuto(now);
                        open = store.getOpen();
                        changed = true;
                    } else if (now - last >= HEARTBEAT_MS) {
                        store.touchOpen(open.id, now);
                    }
                } else {
                    long end = startup ? Math.min(now, last + 10_000L) : now;
                    store.closeOpen(end);
                    open = null;
                    changed = true;
                }
            } else if (active) {
                store.startAuto(now);
                open = store.getOpen();
                changed = true;
            }

            long start = open == null ? 0L : open.startMs;
            boolean activeChanged = active != lastActive;
            lastActive = active;

            MonitorState.update(active, start, true);

            boolean shouldNotify = changed || activeChanged || lastNotifActive != active
                    || start != lastNotifStart
                    || now - lastNotifAt >= NOTIF_REFRESH_MS;
            if (shouldNotify) {
                updateNotification(active, start, now);
            }

            firstCheck = false;
        }
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null) return;
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    scheduleCheck();
                }

                @Override
                public void onLost(Network network) {
                    scheduleCheck();
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    scheduleCheck();
                }
            };
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                connectivityManager.registerNetworkCallback(request, networkCallback,
                        new Handler(Looper.getMainLooper()));
            } else {
                connectivityManager.registerNetworkCallback(request, networkCallback);
            }
        } catch (Exception e) {
            Log.w(TAG, "network callback registration failed; polling still active", e);
        }
    }

    private void schedulePoll() {
        if (handler == null) return;
        handler.removeCallbacks(pollRunnable);
        handler.postDelayed(pollRunnable, POLL_MS);
    }

    private void scheduleCheck() {
        if (handler == null) return;
        handler.removeCallbacks(checkRunnable);
        handler.postDelayed(checkRunnable, 300L);
    }

    private void updateNotification(boolean active, long start, long now) {
        lastNotifAt = now;
        lastNotifActive = active;
        lastNotifStart = start;
        Notification n = buildNotification(active, start, now, true);
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, n);
        } catch (Exception e) {
            Log.w(TAG, "notification update failed", e);
        }
    }

    private Notification buildNotification(boolean active, long start, long now, boolean withStats) {
        long today = 0;
        if (withStats) {
            try {
                today = Stats.compute(store.getAll(), now).todayMs;
            } catch (Exception ignored) {
            }
        }

        String title;
        String text;
        if (active && start > 0) {
            title = getString(R.string.notif_recording) + " · " + Formats.hhmmss(now - start);
            text = withStats
                    ? "本次 " + Formats.compact(now - start) + " · 今日 " + Formats.compact(today)
                    : "后台记录中";
        } else {
            title = getString(R.string.notif_waiting);
            text = withStats ? "后台监控中 · 今日已记录 " + Formats.compact(today) : "后台监控中";
        }

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 11, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent addIntent = new Intent(this, MainActivity.class);
        addIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        addIntent.putExtra(MonitorController.EXTRA_OPEN_ADD, true);
        PendingIntent addPi = PendingIntent.getActivity(this, 12, addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setColor(getColor(R.color.accent))
                .setPriority(Notification.PRIORITY_LOW)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(0, getString(R.string.notif_action_add), addPi);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    private boolean startInForeground() {
        try {
            Notification n = buildNotification(false, 0, System.currentTimeMillis(), false);
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
            foregroundStarted = true;
            return true;
        } catch (Exception e) {
            Log.e(TAG, "unable to enter foreground", e);
            return false;
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
        ch.setDescription(getString(R.string.channel_desc));
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        ch.enableVibration(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
    }
}

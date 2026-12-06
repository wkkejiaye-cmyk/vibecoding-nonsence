package com.vpntime.app.monitor;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.vpntime.app.util.Prefs;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Prefs.isMonitoringEnabled(context)) return;
        String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            MonitorController.start(context);
        }
    }
}

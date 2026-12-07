package com.liubendou.vault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * Lightweight coordinator foreground service (Android 14+ specialUse compliant).
 * Keeps VaultStateProvider synchronized and surfaces sandbox terminal alerts.
 */
public class VaultBackgroundService extends Service {

    private static final String TAG = "LbdBgService";
    private static final String CHANNEL_ID = "liubendou_vault_coordinator";
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        startAsForeground();
        VaultSecurity.ensureHardwareKey();
        VaultSecurity.syncGateConfigToProvider(this);
        handler.postDelayed(tickRunnable, 4000);
    }

    private void startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "LiubendouVault Guard", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
            Notification n = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("LiubendouOS · Vault Guard")
                    .setContentText("System state coordinator active")
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setOngoing(true)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(601, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(601, n);
            }
        }
    }

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            checkSandboxAlert();
            handler.postDelayed(this, 4000);
        }
    };

    private void checkSandboxAlert() {
        try {
            Bundle res = getContentResolver().call(
                    VaultStateProvider.CONTENT_URI,
                    VaultStateProvider.METHOD_POP_ALERT, null, null);
            String reason = (res != null) ? res.getString("alert", "") : "";
            if (reason != null && !reason.trim().isEmpty()) {
                Intent alert = new Intent(this, SecurityAlertActivity.class);
                alert.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                alert.putExtra(SecurityAlertActivity.EXTRA_TRIGGER_REASON, reason.trim());
                startActivity(alert);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to poll pending sandbox alert", t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

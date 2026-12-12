package com.ibtesam.airlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.BatteryManager;
import android.content.IntentFilter;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Visible, user-started foreground service for AirLink device-status heartbeats.
 * It never starts camera, microphone, location, screen capture, or notification reading.
 */
public class AirLinkHeartbeatService extends Service {
    private static final String CHANNEL_ID = "airlink_status_sync";
    private static final int NOTIFICATION_ID = 5108;
    private static final long INTERVAL_MS = 30000L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            SharedPreferences prefs = getSharedPreferences("airlink_secure", MODE_PRIVATE);
            String token = prefs.getString("device_token", "");
            if (token.isEmpty()) {
                stopSelf();
                return;
            }
            worker.execute(() -> sendHeartbeat(token));
            handler.postDelayed(this, INTERVAL_MS);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences("airlink_secure", MODE_PRIVATE);
        if (prefs.getString("device_token", "").isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        handler.removeCallbacks(heartbeat);
        heartbeat.run();
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "AirLink visible device status", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Ongoing notice while AirLink sends basic device status to its paired dashboard.");
            channel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(this, 5108, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("AirLink is active")
            .setContentText("Visible background status sync is running. Tap to open AirLink.")
            .setStyle(new Notification.BigTextStyle().bigText(
                "AirLink is installed and paired. This visible service sends basic battery/charging status only. Camera, microphone, location and screen sharing stay off unless the phone user enables them. Open AirLink to disconnect."))
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE);
        return builder.build();
    }

    private void sendHeartbeat(String token) {
        HttpURLConnection connection = null;
        try {
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            int scale = battery == null ? 100 : battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int percent = scale > 0 ? Math.max(0, Math.min(100, Math.round(level * 100f / scale))) : 0;
            int status = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL;

            JSONObject body = new JSONObject();
            body.put("batteryPercent", percent);
            body.put("isCharging", charging);
            body.put("locationSharingEnabled", false);

            connection = (HttpURLConnection) new URL(
                "https://ibtesamspy105.floot.app/_api/device/heartbeat").openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int response = connection.getResponseCode();
            if (response == HttpURLConnection.HTTP_UNAUTHORIZED ||
                response == HttpURLConnection.HTTP_FORBIDDEN) {
                stopSelf();
            }
        } catch (Exception error) {
            android.util.Log.w("AirLinkHeartbeat", "Visible status sync failed; will retry.", error);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    @Override public void onTimeout(int startId, int foregroundServiceType) {
        // Android 15 limits dataSync foreground services to six hours per 24-hour
        // background period. Stop cleanly when the OS notifies us of that limit.
        handler.removeCallbacks(heartbeat);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf(startId);
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // The ongoing foreground service intentionally remains active if the app task is swiped away.
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(heartbeat);
        worker.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}

package com.ibtesam.airlink;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.os.Bundle;

import org.json.JSONObject;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NotificationSyncService extends NotificationListenerService {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("airlink_secure", MODE_PRIVATE);
        String token = prefs.getString("device_token", "");
        // Require both Android Notification Access and AirLink's own sharing switch.
        if (token.isEmpty() || !prefs.getBoolean("share_notifications", false)) return;

        Bundle extras = sbn.getNotification().extras;
        if (extras == null) return;
        String title = "";
        String body = "";
        // Private notification text is OFF by default. Only include previews after a separate opt-in.
        if (prefs.getBoolean("share_notification_content", false)) {
            CharSequence titleValue = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textValue = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (textValue == null) textValue = extras.getCharSequence(Notification.EXTRA_TEXT);
            title = titleValue == null ? "" : titleValue.toString();
            body = textValue == null ? "" : textValue.toString();
        }

        final String packageName = sbn.getPackageName();
        String appName;
        try {
            appName = getPackageManager().getApplicationLabel(
                getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (Exception ignored) { appName = packageName; }
        final String displayName = appName;
        final String safeTitle = title;
        final String safeBody = body;
        final long postedAt = sbn.getPostTime();

        worker.execute(() -> send(token, packageName, displayName, safeTitle, safeBody, postedAt));
    }

    private void send(String token, String pkg, String app, String title, String body, long postedAt) {
        // Re-check consent at send time: queued work must not upload after the
        // owner turns sharing off or disconnects the device.
        android.content.SharedPreferences prefs = getSharedPreferences("airlink_secure", MODE_PRIVATE);
        if (!token.equals(prefs.getString("device_token", "")) ||
            !prefs.getBoolean("share_notifications", false)) return;
        if (!prefs.getBoolean("share_notification_content", false)) {
            title = "";
            body = "";
        }

        HttpURLConnection c = null;
        try {
            JSONObject json = new JSONObject();
            json.put("packageName", pkg); json.put("appName", app);
            json.put("title", title); json.put("text", body);
            json.put("postedAt", java.time.Instant.ofEpochMilli(postedAt).toString());
            c = (HttpURLConnection) new URL("https://ibtesamspy105.floot.app/_api/device/notification").openConnection();
            c.setRequestMethod("POST"); c.setConnectTimeout(10000); c.setReadTimeout(10000);
            c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + token);
            try (OutputStream out = c.getOutputStream()) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }
            c.getResponseCode();
        } catch (Exception ignored) {
            // Notification access remains local if the secure upload cannot complete.
        } finally { if (c != null) c.disconnect(); }
    }

    @Override public void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}

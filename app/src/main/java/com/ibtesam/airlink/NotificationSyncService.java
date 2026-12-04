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
        // Android Notification Access alone is not consent to upload: require the app's own sharing switch too.
        if (token.isEmpty() || !prefs.getBoolean("share_notifications", false)) return;

        Bundle extras = sbn.getNotification().extras;
        if (extras == null) return;
        CharSequence titleValue = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence textValue = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (textValue == null) textValue = extras.getCharSequence(Notification.EXTRA_TEXT);
        final String title = titleValue == null ? "" : titleValue.toString();
        final String body = textValue == null ? "" : textValue.toString();
        if (title.isEmpty() && body.isEmpty()) return;

        final String packageName = sbn.getPackageName();
        String appName;
        try {
            appName = getPackageManager().getApplicationLabel(
                getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (Exception ignored) { appName = packageName; }
        final String displayName = appName;
        final long postedAt = sbn.getPostTime();

        worker.execute(() -> send(token, packageName, displayName, title, body, postedAt));
    }

    private void send(String token, String pkg, String app, String title, String body, long postedAt) {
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

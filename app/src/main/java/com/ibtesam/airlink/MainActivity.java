package com.ibtesam.airlink;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.Typeface;
import android.graphics.Color;

import java.util.Map;

public class MainActivity extends Activity {
    private static final int LOCATION_REQUEST = 41;
    private static final int PHOTO_REQUEST = 42;
    private static final int SCREEN_SHARE_REQUEST = 43;
    private static final String HOME_URL = "https://ibtesamspy105.floot.app";
    private TextView locationStatus;
    private TextView usageStatus;
    private TextView photoStatus;
    private TextView screenStatus;
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildScreen();
        refreshStatus();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView label(String value, int size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(Color.rgb(30, 41, 59));
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        v.setPadding(0, dp(5), 0, dp(5));
        return v;
    }

    private Button action(String title, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setOnClickListener(listener);
        return b;
    }

    private void addRow(LinearLayout parent, String title, TextView status, String buttonText,
                        View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        card.setBackgroundColor(Color.rgb(241, 245, 249));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMargins(0, dp(5), 0, dp(5));
        parent.addView(card, cp);
        card.addView(label(title, 16, true));
        card.addView(status);
        card.addView(action(buttonText, listener));
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(14), dp(16), dp(18));
        scroll.addView(page);

        page.addView(label("AirLink", 26, true));
        page.addView(label("Your device • Permission-based companion", 14, false));
        page.addView(label("Choose what this device shares. You can revoke access in Android Settings at any time.", 14, false));

        locationStatus = label("", 13, false);
        addRow(page, "Live location permission", locationStatus, "Allow location",
            v -> requestLocation());

        usageStatus = label("", 13, false);
        addRow(page, "Screen time and app usage", usageStatus, "Open usage access settings",
            v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));

        TextView notificationStatus = label("Notification access is optional and must be enabled by the device user.", 13, false);
        addRow(page, "Notification access", notificationStatus, "Open notification access settings",
            v -> startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));

        photoStatus = label("No photo selected.", 13, false);
        addRow(page, "Shared photos", photoStatus, "Choose photos",
            v -> choosePhoto());

        screenStatus = label("Screen sharing is off.", 13, false);
        addRow(page, "Screen sharing", screenStatus, "Request screen-share approval",
            v -> requestScreenShare());

        page.addView(label("AirLink web dashboard", 18, true));
        page.addView(label("Pairing and account controls are available in the dashboard.", 13, false));
        Button refresh = action("Refresh device status", v -> refreshStatus());
        page.addView(refresh);
        webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.setWebViewClient(new WebViewClient());
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(620));
        page.addView(webView, wp);
        webView.loadUrl(HOME_URL);
        setContentView(scroll);
    }

    private void requestLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            refreshStatus();
            return;
        }
        requestPermissions(new String[] {
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        }, LOCATION_REQUEST);
    }

    private void choosePhoto() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, "Select a photo to share"), PHOTO_REQUEST);
    }

    private void requestScreenShare() {
        MediaProjectionManager manager =
            (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (manager != null) {
            startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_SHARE_REQUEST);
        }
    }

    private boolean hasUsageAccess() {
        AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) return false;
        int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private void refreshStatus() {
        if (locationStatus != null) {
            boolean allowed = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            locationStatus.setText(allowed
                ? "Permission granted. Location is not being transmitted in this build."
                : "Permission not granted. Nothing is being shared.");
        }
        if (usageStatus != null) {
            usageStatus.setText(hasUsageAccess()
                ? "Usage access enabled. " + getTodayUsage()
                : "Usage access is off. Enable it to view on-device usage.");
        }
    }

    private String getTodayUsage() {
        UsageStatsManager manager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (manager == null) return "Usage data unavailable.";
        long now = System.currentTimeMillis();
        long start = now - 24L * 60L * 60L * 1000L;
        Map<String, UsageStats> stats = manager.queryAndAggregateUsageStats(start, now);
        long total = 0;
        if (stats != null) {
            for (UsageStats item : stats.values()) total += item.getTotalTimeInForeground();
        }
        long minutes = total / 60000L;
        return "Last 24 hours: " + (minutes / 60) + "h " + (minutes % 60) + "m foreground use.";
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_REQUEST) refreshStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PHOTO_REQUEST && resultCode == RESULT_OK && data != null) {
            Uri selected = data.getData();
            if (selected != null && photoStatus != null) {
                photoStatus.setText("Photo selected on this device. It has not been uploaded.");
            }
        } else if (requestCode == SCREEN_SHARE_REQUEST && screenStatus != null) {
            screenStatus.setText(resultCode == RESULT_OK
                ? "Android approval received. Live streaming is not yet connected."
                : "Screen sharing was not approved. Sharing remains off.");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}

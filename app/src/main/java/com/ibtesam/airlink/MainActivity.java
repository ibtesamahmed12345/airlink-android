package com.ibtesam.airlink;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.projection.MediaProjectionManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.view.Surface;
import android.view.TextureView;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.Typeface;
import android.graphics.Color;

import org.json.JSONObject;
import org.json.JSONArray;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int LOCATION_REQUEST = 41;
    private static final int PHOTO_REQUEST = 42;
    private static final int SCREEN_SHARE_REQUEST = 43;
    private static final int CAMERA_REQUEST = 44;
    private static final String API = "https://ibtesamspy105.floot.app/_api/";
    private static final String HOME_URL = "https://ibtesamspy105.floot.app";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private EditText codeInput;
    private TextView pairStatus, locationStatus, usageStatus, photoStatus, screenStatus, notificationStatus;
    private WebView webView;
    private TextureView cameraPreview;
    private TextView cameraStatus;
    private boolean cameraRequested = false;
    private CameraDevice cameraDevice;
    private CameraCaptureSession cameraSession;
    private boolean shareLocation = false;
    private Location lastLocation;
    private LocationManager locationManager;

    private final Runnable heartbeatLoop = new Runnable() {
        @Override public void run() {
            if (shareLocation && hasLocationPermission()) startLocationUpdates();
            sendHeartbeat();
            if (prefs.getBoolean("share_screen_time", false)) syncDailyUsage();
            handler.postDelayed(this, 60000);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("airlink_secure", MODE_PRIVATE);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        buildScreen();
        refreshStatus();
        if (!prefs.getString("device_token", "").isEmpty()) {
            pairStatus.setText("This phone is paired. Heartbeats are sent while AirLink is open.");
            handler.post(heartbeatLoop);
        }
    }

    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + 0.5f); }
    private TextView label(String value, int size, boolean bold) {
        TextView v = new TextView(this); v.setText(value); v.setTextSize(size);
        v.setTextColor(Color.rgb(30,41,59)); if (bold) v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        v.setPadding(0,dp(5),0,dp(5)); return v;
    }
    private Button action(String title, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false); b.setOnClickListener(listener); return b;
    }
    private void addCard(LinearLayout parent,String title,View... views) {
        LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14),dp(10),dp(14),dp(10)); card.setBackgroundColor(Color.rgb(241,245,249));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2); cp.setMargins(0,dp(5),0,dp(5));
        parent.addView(card,cp); card.addView(label(title,16,true)); for(View v:views) card.addView(v);
    }
    private EditText edit(String hint, int max) {
        EditText e=new EditText(this); e.setSingleLine(true); e.setHint(hint);
        e.setTextSize(15); e.setPadding(dp(10),dp(7),dp(10),dp(7)); return e;
    }

    private void buildScreen() {
        ScrollView scroll=new ScrollView(this);
        LinearLayout page=new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16),dp(14),dp(16),dp(18)); scroll.addView(page);
        page.addView(label("AirLink",26,true));
        page.addView(label("Permission-based Android companion",14,false));
        page.addView(label("Enter the one-time code shown under the QR code on your owner dashboard. The phone user controls every permission and can disconnect at any time.",14,false));
        
        TextView privacyStatus=label("Privacy status: all optional sharing starts OFF. Each feature needs its own permission and Start action.",13,true);
        addCard(page,"Privacy center",privacyStatus,
            action("Stop ALL sharing now",v->stopAllSharing()));

        codeInput=edit("Enter 8-digit dashboard code",8);
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        pairStatus=label("Step 1: Create a code in the owner dashboard, then enter it here.",13,false);
        addCard(page,"1. Enter the dashboard code",codeInput,
            action("Connect AirLink",v->requestPairing()),pairStatus,
            action("Disconnect this phone",v->disconnectDevice()));

        locationStatus=label("",13,false);
        addCard(page,"Location sharing (optional)",locationStatus,
            action("Allow location permission",v->requestLocation()),
            action("Start location sharing",v->startLocationSharing()),
            action("Stop location sharing",v->stopLocationSharing()));

        usageStatus=label("",13,false);
        addCard(page,"Screen time and app usage",usageStatus,
            action("Open usage access settings",v->startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))),
            action("Share daily screen time with owner",v->enableUsageSharing()),
            action("Stop screen-time sharing",v->disableUsageSharing()));

        notificationStatus=label("OFF. Notifications are not shared until you enable Android access and then turn sharing on here.",13,false);
        addCard(page,"Notification access (optional)",notificationStatus,
            action("Open Android notification access settings",v->startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))),
            action("Start notification sharing",v->enableNotificationSharing()),
            action("Stop notification sharing",v->disableNotificationSharing()));

        photoStatus=label("No photo selected.",13,false);
        addCard(page,"Selected photos",photoStatus,action("Choose a photo",v->choosePhoto()));

        cameraStatus=label("Camera is OFF. The camera preview stays on this phone only; the owner dashboard cannot start or stop it.",13,false);
        cameraPreview=new TextureView(this);
        cameraPreview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
            @Override public void onSurfaceTextureAvailable(SurfaceTexture surface,int width,int height){if(cameraRequested)openLocalCamera();}
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface,int width,int height){}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface){closeLocalCamera();return true;}
            @Override public void onSurfaceTextureUpdated(SurfaceTexture surface){}
        });
        cameraPreview.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(220)));
        addCard(page,"Phone camera preview (local only)",cameraStatus,cameraPreview,
            action("Start camera preview on this phone",v->startLocalCamera()),
            action("Stop camera on this phone",v->stopLocalCamera()));

        screenStatus=label("Screen sharing is off.",13,false);
        addCard(page,"Screen sharing",screenStatus,action("Request Android screen approval",v->requestScreenShare()));

        page.addView(label("Owner dashboard",18,true));
        page.addView(label("Use the same account to approve pairing and view the phone status.",13,false));
        page.addView(action("Refresh device status",v->refreshStatus()));
        webView=new WebView(this); webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true); webView.setWebViewClient(new WebViewClient());
        page.addView(webView,new LinearLayout.LayoutParams(-1,dp(620)));
        webView.loadUrl(HOME_URL); setContentView(scroll);
    }

    private JSONObject postJson(String route, JSONObject body, String bearer) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(API+route).openConnection();
        c.setRequestMethod("POST"); c.setConnectTimeout(15000); c.setReadTimeout(15000);
        c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json");
        if (bearer!=null && !bearer.isEmpty()) c.setRequestProperty("Authorization","Bearer "+bearer);
        try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
        int status=c.getResponseCode(); InputStream in=status>=200&&status<300?c.getInputStream():c.getErrorStream();
        StringBuilder raw=new StringBuilder(); try(BufferedReader reader=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null)raw.append(line);}
        c.disconnect(); JSONObject result=new JSONObject(raw.toString());
        if(status<200||status>=300) throw new Exception(result.optString("error","Request failed ("+status+")"));
        return result;
    }
    private void requestPairing() {
        String code=codeInput.getText().toString().replaceAll("\\D","");
        if(code.length()!=8){pairStatus.setText("Please enter the 8-digit dashboard code.");return;}
        pairStatus.setText("Connecting securely…");
        network.execute(()->{try{
            JSONObject b=new JSONObject();b.put("code",code);b.put("deviceName",android.os.Build.MODEL);
            b.put("deviceModel",android.os.Build.MODEL);b.put("osVersion",android.os.Build.VERSION.RELEASE);
            JSONObject result=postJson("pairing/claim",b,null);
            String token=result.getString("accessToken");
            prefs.edit().putString("device_token",token).apply();
            runOnUiThread(()->{
                codeInput.setVisibility(View.GONE);
                pairStatus.setText("Connected to your AirLink dashboard. Complete the optional permissions below.");
                sendHeartbeat();handler.removeCallbacks(heartbeatLoop);handler.post(heartbeatLoop);
            });
        }catch(Exception e){runOnUiThread(()->pairStatus.setText("Pairing failed: "+e.getMessage()));}});
    }
    private void stopAllSharing() {
        stopLocationSharing();
        disableUsageSharing();
        disableNotificationSharing();
        // Camera preview is local-only and is never remotely controlled by the dashboard.
        stopLocalCamera();
        if (screenStatus != null) screenStatus.setText("Screen sharing OFF. No screen stream is running.");
        if (photoStatus != null) photoStatus.setText("No photo transfer is active. Selected photos remain local.");
        refreshStatus();
        if (pairStatus != null) pairStatus.setText("All supported sharing switches are OFF. Device remains paired.");
    }


    private void startLocalCamera() {
        cameraRequested = true;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST);
            if (cameraStatus != null) cameraStatus.setText("Camera permission requested. Allow it on this phone to continue.");
            return;
        }
        if (cameraPreview != null && cameraPreview.isAvailable()) openLocalCamera();
        else if (cameraStatus != null) cameraStatus.setText("Preparing the camera preview…");
    }

    private void openLocalCamera() {
        if (!cameraRequested || cameraDevice != null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String selectedId = null;
            for (String id : manager.getCameraIdList()) {
                android.hardware.camera2.CameraCharacteristics c = manager.getCameraCharacteristics(id);
                Integer facing = c.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK) { selectedId = id; break; }
                if (selectedId == null) selectedId = id;
            }
            if (selectedId == null) { cameraStatus.setText("No camera is available on this phone."); return; }
            manager.openCamera(selectedId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    if (!cameraRequested) { camera.close(); return; }
                    cameraDevice = camera;
                    createLocalPreviewSession();
                    cameraStatus.setText("Camera ON • preview is visible on this phone only. Android's green privacy indicator may appear. The dashboard has no camera control.");
                }
                @Override public void onDisconnected(CameraDevice camera) { camera.close(); if (cameraDevice == camera) cameraDevice = null; }
                @Override public void onError(CameraDevice camera, int error) {
                    camera.close(); if (cameraDevice == camera) cameraDevice = null;
                    runOnUiThread(() -> cameraStatus.setText("Camera could not start. Check camera availability and permission."));
                }
            }, handler);
        } catch (SecurityException e) {
            cameraStatus.setText("Camera permission is not available.");
        } catch (CameraAccessException e) {
            cameraStatus.setText("Camera is busy or unavailable.");
        }
    }

    private void createLocalPreviewSession() {
        try {
            if (cameraDevice == null || cameraPreview == null || !cameraPreview.isAvailable()) return;
            SurfaceTexture texture = cameraPreview.getSurfaceTexture();
            if (texture == null) return;
            texture.setDefaultBufferSize(cameraPreview.getWidth(), cameraPreview.getHeight());
            Surface surface = new Surface(texture);
            CaptureRequest.Builder request = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(surface);
            cameraDevice.createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession session) {
                    if (cameraDevice == null || !cameraRequested) { session.close(); surface.release(); return; }
                    cameraSession = session;
                    try { session.setRepeatingRequest(request.build(), null, handler); }
                    catch (CameraAccessException e) { runOnUiThread(() -> cameraStatus.setText("Preview could not be started.")); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession session) {
                    session.close(); surface.release();
                    runOnUiThread(() -> cameraStatus.setText("Camera preview setup failed."));
                }
            }, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            cameraStatus.setText("Camera preview setup failed.");
        }
    }

    private void stopLocalCamera() {
        cameraRequested = false;
        if (cameraSession != null) { try { cameraSession.stopRepeating(); } catch (Exception ignored) {} cameraSession.close(); cameraSession = null; }
        if (cameraDevice != null) { cameraDevice.close(); cameraDevice = null; }
        if (cameraStatus != null) cameraStatus.setText("Camera OFF. No camera preview is running.");
    }

    private void closeLocalCamera() {
        if (cameraSession != null) { try { cameraSession.stopRepeating(); } catch (Exception ignored) {} cameraSession.close(); cameraSession = null; }
        if (cameraDevice != null) { cameraDevice.close(); cameraDevice = null; }
    }

    private void disconnectDevice() {
        handler.removeCallbacks(heartbeatLoop); stopLocationSharing();
        prefs.edit().remove("device_token").apply(); pairStatus.setText("Local token removed. Ask the owner to revoke this device in the dashboard.");
    }
    private void sendHeartbeat() {
        String token=prefs.getString("device_token","");
        if(token.isEmpty())return;
        network.execute(()->{try{
            JSONObject b=new JSONObject();b.put("batteryPercent",batteryPercent());b.put("isCharging",isCharging());
            b.put("locationSharingEnabled",shareLocation && lastLocation!=null);
            if(shareLocation && lastLocation!=null){b.put("latitude",lastLocation.getLatitude());b.put("longitude",lastLocation.getLongitude());}
            postJson("device/heartbeat",b,token);
            runOnUiThread(()->pairStatus.setText("Connected • last status update "+java.text.DateFormat.getTimeInstance().format(new java.util.Date())));
        }catch(Exception e){runOnUiThread(()->pairStatus.setText("Connection issue: "+e.getMessage()));}});
    }
    private int batteryPercent() {
        android.content.IntentFilter f=new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
        Intent i=registerReceiver(null,f); if(i==null)return 0;
        int level=i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL,-1);
        int scale=i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE,-1);
        return scale>0?Math.max(0,Math.min(100,Math.round(level*100f/scale))):0;
    }
    private boolean isCharging() {
        Intent i=registerReceiver(null,new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if(i==null)return false; int s=i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS,-1);
        return s==android.os.BatteryManager.BATTERY_STATUS_CHARGING||s==android.os.BatteryManager.BATTERY_STATUS_FULL;
    }
    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    private void requestLocation() {
        if(!hasLocationPermission())requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOCATION_REQUEST);
        else refreshStatus();
    }
    private void startLocationSharing() {
        if(prefs.getString("device_token","").isEmpty()){locationStatus.setText("Pair and connect this phone first.");return;}
        if(!hasLocationPermission()){requestLocation();return;}
        shareLocation=true;startLocationUpdates();sendHeartbeat();
        locationStatus.setText("Location sharing ON while AirLink is open. Stop sharing below to end it.");
    }
    private void stopLocationSharing() {
        shareLocation=false;
        if(locationManager!=null)try{locationManager.removeUpdates(locationListener);}catch(SecurityException ignored){}
        lastLocation=null;sendHeartbeat();
        if(locationStatus!=null)locationStatus.setText("Location sharing OFF. No new coordinates will be sent.");
    }
    private void startLocationUpdates() {
        if(!hasLocationPermission()||locationManager==null)return;
        try{
            if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,15000,10,locationListener,Looper.getMainLooper());
            else locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,15000,25,locationListener,Looper.getMainLooper());
            Location last=locationManager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);if(last!=null)lastLocation=last;
        }catch(SecurityException ignored){}
    }
    private final LocationListener locationListener=new LocationListener(){
        @Override public void onLocationChanged(Location location){lastLocation=location;sendHeartbeat();if(locationStatus!=null)locationStatus.setText("Location sharing ON • updated "+java.text.DateFormat.getTimeInstance().format(new java.util.Date()));}
    };
    private boolean hasNotificationAccess() {
        String enabled=Settings.Secure.getString(getContentResolver(),"enabled_notification_listeners");
        return enabled!=null && enabled.contains(getPackageName()+"/"+NotificationSyncService.class.getName());
    }
    private void enableNotificationSharing() {
        if(prefs.getString("device_token","").isEmpty()){notificationStatus.setText("Pair this phone first.");return;}
        if(!hasNotificationAccess()){notificationStatus.setText("First enable AirLink in Android Notification Access settings.");startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));return;}
        prefs.edit().putBoolean("share_notifications",true).apply();
        notificationStatus.setText("ON. New notifications may include private message previews. Tap Stop to turn sharing off.");
    }
    private void disableNotificationSharing() {
        prefs.edit().putBoolean("share_notifications",false).apply();
        notificationStatus.setText("OFF. New notifications will not be uploaded by AirLink.");
    }
    private boolean hasUsageAccess() {
        AppOpsManager a=(AppOpsManager)getSystemService(Context.APP_OPS_SERVICE);return a!=null&&a.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),getPackageName())==AppOpsManager.MODE_ALLOWED;
    }
    private long todayStartMillis() {
        java.util.Calendar cal=java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY,0);cal.set(java.util.Calendar.MINUTE,0);
        cal.set(java.util.Calendar.SECOND,0);cal.set(java.util.Calendar.MILLISECOND,0);
        return cal.getTimeInMillis();
    }
    private String getTodayUsage() {
        UsageStatsManager m=(UsageStatsManager)getSystemService(USAGE_STATS_SERVICE);if(m==null)return "Usage unavailable.";
        long now=System.currentTimeMillis();Map<String,android.app.usage.UsageStats> s=m.queryAndAggregateUsageStats(todayStartMillis(),now);long total=0;
        if(s!=null)for(android.app.usage.UsageStats x:s.values())total+=x.getTotalTimeInForeground();
        long mins=Math.min(1440,total/60000);return "Today: "+(mins/60)+"h "+(mins%60)+"m foreground use. Sharing: "+(prefs.getBoolean("share_screen_time",false)?"ON":"OFF")+".";
    }
    private void enableUsageSharing() {
        if(prefs.getString("device_token","").isEmpty()){usageStatus.setText("Pair and connect this phone first.");return;}
        if(!hasUsageAccess()){usageStatus.setText("First open Usage Access settings and allow AirLink.");startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));return;}
        prefs.edit().putBoolean("share_screen_time",true).apply();
        usageStatus.setText("Daily screen-time sharing ON. App usage is sent to the owner dashboard while AirLink is open. Tap Stop to revoke.");
        syncDailyUsage();
    }
    private void disableUsageSharing() {
        prefs.edit().putBoolean("share_screen_time",false).apply();
        if(usageStatus!=null)usageStatus.setText("Screen-time sharing OFF. No more usage reports will be sent.");
    }
    private void syncDailyUsage() {
        final String token=prefs.getString("device_token","");
        if(token.isEmpty()||!prefs.getBoolean("share_screen_time",false)||!hasUsageAccess())return;
        final long start=todayStartMillis(), now=System.currentTimeMillis();
        network.execute(()->{try{
            UsageStatsManager manager=(UsageStatsManager)getSystemService(USAGE_STATS_SERVICE);
            if(manager==null)return;
            Map<String,android.app.usage.UsageStats> stats=manager.queryAndAggregateUsageStats(start,now);
            long totalMs=0;List<android.app.usage.UsageStats> sorted=new ArrayList<>();
            if(stats!=null)for(android.app.usage.UsageStats item:stats.values()){
                if(item.getTotalTimeInForeground()>0){totalMs+=item.getTotalTimeInForeground();sorted.add(item);}
            }
            Collections.sort(sorted,(a,b)->Long.compare(b.getTotalTimeInForeground(),a.getTotalTimeInForeground()));
            JSONArray apps=new JSONArray();int count=0;
            for(android.app.usage.UsageStats item:sorted){
                if(count++>=50)break;
                String pkg=item.getPackageName(), appName=pkg;
                try{appName=getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception ignored){}
                JSONObject app=new JSONObject();app.put("packageName",pkg);app.put("appName",appName);
                app.put("minutes",Math.min(1440,item.getTotalTimeInForeground()/60000));apps.put(app);
            }
            JSONObject payload=new JSONObject();
            payload.put("usageDate",new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date(start)));
            payload.put("totalForegroundMinutes",Math.min(1440,totalMs/60000));payload.put("appUsage",apps);
            postJson("device/usage",payload,token);
            runOnUiThread(()->{if(usageStatus!=null)usageStatus.setText(getTodayUsage()+" • Synced to owner dashboard.");});
        }catch(Exception e){runOnUiThread(()->{if(usageStatus!=null)usageStatus.setText("Usage sync issue: "+e.getMessage());});}});
    }
    private void refreshStatus() {
        if(locationStatus!=null)locationStatus.setText(hasLocationPermission()?"Location permission granted. Sharing is "+(shareLocation?"ON":"OFF")+".":"Location permission not granted.");
        if(usageStatus!=null)usageStatus.setText(hasUsageAccess()?getTodayUsage():"Usage access is off. Enable it to view on-device usage.");
        if(notificationStatus!=null)notificationStatus.setText("Android access: "+(hasNotificationAccess()?"Granted":"Not granted")+" • Sharing: "+(prefs.getBoolean("share_notifications",false)?"ON":"OFF"));
    }
    private void choosePhoto() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i,PHOTO_REQUEST);
    }
    private void requestScreenShare() {
        MediaProjectionManager m=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
        if(m!=null)startActivityForResult(m.createScreenCaptureIntent(),SCREEN_SHARE_REQUEST);
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==LOCATION_REQUEST)refreshStatus();if(r==CAMERA_REQUEST){if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED){if(cameraPreview!=null&&cameraPreview.isAvailable())openLocalCamera();else cameraStatus.setText("Permission granted. Preparing preview…");}else{cameraRequested=false;cameraStatus.setText("Camera permission denied. Camera remains OFF.");}}}
    @Override protected void onActivityResult(int r,int result,Intent data) {
        super.onActivityResult(r,result,data);
        if(r==PHOTO_REQUEST&&result==RESULT_OK&&data!=null){Uri u=data.getData();if(u!=null){photoStatus.setText("A photo was selected locally. Upload/transfer is not implemented yet.");}}
        else if(r==SCREEN_SHARE_REQUEST&&screenStatus!=null)screenStatus.setText(result==RESULT_OK?"Android approved screen capture. Remote live streaming is not implemented yet.":"Screen sharing not approved; sharing remains off.");
    }
    @Override protected void onResume(){super.onResume();if(webView!=null)webView.onResume();refreshStatus();if(!prefs.getString("device_token","").isEmpty()){sendHeartbeat();if(prefs.getBoolean("share_screen_time",false))syncDailyUsage();handler.removeCallbacks(heartbeatLoop);handler.postDelayed(heartbeatLoop,60000);}}
    @Override protected void onPause(){stopLocalCamera();if(webView!=null)webView.onPause();handler.removeCallbacks(heartbeatLoop);if(locationManager!=null)try{locationManager.removeUpdates(locationListener);}catch(SecurityException ignored){}super.onPause();}
    @Override public void onBackPressed(){if(webView!=null&&webView.canGoBack())webView.goBack();else super.onBackPressed();}
    @Override protected void onDestroy(){stopLocalCamera();handler.removeCallbacks(heartbeatLoop);if(webView!=null)webView.destroy();network.shutdown();super.onDestroy();}
}

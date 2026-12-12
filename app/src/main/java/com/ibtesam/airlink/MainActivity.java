package com.ibtesam.airlink;

import android.Manifest;
import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.app.AlertDialog;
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
import android.hardware.Camera;
import android.hardware.camera2.CameraManager;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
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
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private static final int LOCATION_REQUEST = 41;
    private static final int PHOTO_REQUEST = 42;
    private static final int SCREEN_SHARE_REQUEST = 43;
    private static final int CAMERA_REQUEST = 44;
    private static final int AUDIO_REQUEST = 45;
    private static final int DEVICE_ADMIN_REQUEST = 46;
    private static final String API = "https://ibtesamspy105.floot.app/_api/";
    private static final String HOME_URL = "https://ibtesamspy105.floot.app";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final AtomicBoolean commandPollInFlight = new AtomicBoolean(false);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private EditText codeInput, approvedTokenInput;
    private TextView pairStatus, locationStatus, usageStatus, photoStatus, screenStatus, notificationStatus, cameraStatus, audioStatus, permissionGuideStatus;
    private SurfaceView cameraPreview;
    private Camera previewCamera;
    private CameraManager cameraManager;
    private String torchCameraId;
    private boolean cameraRequested=false;
    private boolean localCameraPermissionPending=false;
    private boolean permissionGuideCameraPending=false;
    private WebRtcCameraStreamer remoteCameraStreamer;
    private WebRtcAudioStreamer remoteAudioStreamer;
    private WebRtcScreenStreamer remoteScreenStreamer;
    private String pendingScreenCommandId = "";
    private String pendingScreenCommandToken = "";
    private boolean remoteCameraStarting = false;
    private boolean remoteAudioStarting = false;
    private int cameraStartGeneration = 0;
    private int audioStartGeneration = 0;
    private String ownerUserId="";
    private String pairedDeviceId="";
    private WebView webView;
    private boolean shareLocation = false;
    private Location lastLocation;
    private LocationManager locationManager;

    // Keep control commands responsive while AirLink is open, without tying polling to media sessions.
    private final Runnable commandPollLoop = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (!prefs.getString("device_token", "").isEmpty()) pollOwnerCommands();
            handler.postDelayed(this, 4000);
        }
    };

    private final Runnable heartbeatLoop = new Runnable() {
        @Override public void run() {
            if (shareLocation && hasLocationPermission()) startLocationUpdates();
            sendHeartbeat();
            if (prefs.getBoolean("share_screen_time", false)) syncDailyUsage();
            handler.postDelayed(this, 15000);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("airlink_secure", MODE_PRIVATE);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        buildScreen();
        refreshStatus();
        if (!prefs.getString("device_token", "").isEmpty()) {
            pairStatus.setText("This phone is paired. Visible background status sync is active; optional sharing remains OFF.");
            loadDeviceSession(prefs.getString("device_token", ""));
            startHeartbeatService();
            handler.post(commandPollLoop);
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
        page.addView(label("Enter the permanent 8-digit code from your AirLink dashboard. This phone connects automatically and receives its own revocable device token. Camera access is disclosed here; Android privacy indicators remain visible.",14,false));
        page.addView(label("Home-screen shortcut note: removing only the shortcut does NOT uninstall AirLink or erase its pairing. The AirLink app icon remains visible in the normal app list and Settings; AirLink is not hidden. When paired, a visible ongoing notification shows that basic battery/charging status sync is running. Tap the notification to reopen AirLink. Android may still stop long-running background work or a force-stopped app; camera, microphone, location and screen sharing are separate and remain phone-owner controlled.",13,true));
        
        TextView privacyStatus=label("Privacy status: all optional sharing starts OFF. Each feature needs its own permission and Start action.",13,true);
        addCard(page,"Privacy center",privacyStatus,
            action("Stop ALL sharing now",v->stopAllSharing()));

        permissionGuideStatus=label("",13,false);
        addCard(page,"Guided Android permission setup",permissionGuideStatus,
            action("1. Camera permission",v->requestCameraPermissionForGuide()),
            action("2. Location permission",v->requestLocation()),
            action("3. Microphone permission (only when audio is used)",v->confirmMicrophonePermission()),
            action("4. Notification Access settings",v->openNotificationAccessSettings()),
            action("5. Screen sharing — Android confirmation",v->requestScreenShare()),
            action("6. Device Admin — approve on this phone",v->confirmDeviceAdminSetup()),
            action("Refresh permission status",v->refreshPermissionGuide()));

        batteryStatus=label("",13,false);
        addCard(page,"Visible background status sync",batteryStatus,
            action("Allow AirLink status notification",v->requestStatusNotificationPermission()),
            action("Open Android battery optimization option",v->requestBatteryExemption()),
            action("Refresh battery status",v->refreshBatteryStatus()));

        codeInput=edit("Enter 8-digit AirLink code",8);
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        codeInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
        pairStatus=label("Enter the permanent 8-digit code. This phone will connect automatically; no dashboard approval is required.",13,false);
        approvedTokenInput=edit("Device token (managed automatically)",2048);
        addCard(page,"1. Automatic secure pairing",codeInput,
            action("Connect AirLink account",v->requestPairing()),pairStatus,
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

        notificationStatus=label("OFF. Notification metadata only is the default; private previews stay OFF.",13,false);
        addCard(page,"Notification access (optional)",notificationStatus,
            action("Open Android notification access settings",v->startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))),
            action("Start metadata-only notification sync",v->enableNotificationSharing()),
            action("Allow private title and message previews",v->enableNotificationContent()),
            action("Disable private notification previews",v->disableNotificationContent()),
            action("Stop notification sharing",v->disableNotificationSharing()));

        photoStatus=label("No photo selected.",13,false);
        addCard(page,"Selected photos",photoStatus,action("Choose a photo",v->choosePhoto()));

        cameraStatus=label("Camera OFF. Camera use requires Android permission. When active, the system camera privacy indicator remains visible.",13,false);
        cameraPreview=new SurfaceView(this);
        cameraPreview.setVisibility(View.GONE);
        cameraPreview.getHolder().addCallback(new SurfaceHolder.Callback(){
            @Override public void surfaceCreated(SurfaceHolder holder){if(cameraRequested)openLocalCamera();}
            @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
            @Override public void surfaceDestroyed(SurfaceHolder holder){closeLocalCamera();}
        });
        TextView remoteCameraStatus=label("",13,true);
        refreshRemoteCameraStatus(remoteCameraStatus);
        addCard(page,"Camera access (phone owner controlled)",cameraStatus,remoteCameraStatus,cameraPreview,
            action("Agree to camera requests (one-time consent)",v->{
                prefs.edit().putBoolean("allow_remote_camera",true).apply();
                refreshRemoteCameraStatus(remoteCameraStatus);
            }),
            action("Revoke camera consent",v->{
                prefs.edit().putBoolean("allow_remote_camera",false).apply();
                stopLocalCamera();stopRemoteCameraStream(true);setFlashlight(false);
                refreshRemoteCameraStatus(remoteCameraStatus);
            }),
            action("Start camera on this phone",v->startLocalCamera()),
            action("Stop camera / live stream",v->{stopLocalCamera();stopRemoteCameraStream(true);}),
            action("Flashlight ON",v->setFlashlight(true)),
            action("Flashlight OFF",v->setFlashlight(false)));

        audioStatus=label("Microphone OFF. Live audio requires phone-owner approval and Android microphone permission. The system microphone privacy indicator remains visible.",13,false);
        addCard(page,"Live microphone audio (phone owner controlled)",audioStatus,
            action("Agree to microphone requests (one-time consent)",v->{prefs.edit().putBoolean("allow_remote_audio",true).apply();audioStatus.setText("Microphone request consent ON. Every live session still requires Accept.");}),
            action("Revoke microphone consent",v->{prefs.edit().putBoolean("allow_remote_audio",false).apply();stopRemoteAudioStream(true);audioStatus.setText("Microphone consent revoked; live audio stopped.");}),
            action("Stop live microphone audio",v->stopRemoteAudioStream(true)));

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

    private JSONObject getJson(String route, String bearer) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(API+route).openConnection();
        c.setRequestMethod("GET"); c.setConnectTimeout(12000); c.setReadTimeout(12000);
        if(bearer!=null&&!bearer.isEmpty())c.setRequestProperty("Authorization","Bearer "+bearer);
        int status=c.getResponseCode(); InputStream in=status>=200&&status<300?c.getInputStream():c.getErrorStream();
        StringBuilder raw=new StringBuilder();try(BufferedReader reader=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null)raw.append(line);}
        c.disconnect();JSONObject result=new JSONObject(raw.toString());
        if(status<200||status>=300)throw new Exception(result.optString("error","Request failed ("+status+")"));
        return result;
    }
    private void loadDeviceSession(String token) {
        if (token == null || token.isEmpty()) return;
        network.execute(() -> { try {
            JSONObject session = getJson("device/session", token);
            ownerUserId = session.optString("ownerUserId", "");
            pairedDeviceId = session.optString("deviceId", "");
        } catch (Exception e) { android.util.Log.w("AirLink", "Could not load device routing session", e); }});
    }

    private void sendCameraRealtimeSignal(String type, String sdp, org.webrtc.IceCandidate candidate) {
        final String token = prefs.getString("device_token", "");
        final String owner = ownerUserId;
        final String device = pairedDeviceId;
        if (token.isEmpty() || owner.isEmpty() || device.isEmpty()) return;
        network.execute(() -> { try {
            JSONObject data = new JSONObject(); data.put("deviceId", device); data.put("kind", "camera-signal"); data.put("type", type);
            if (sdp != null) data.put("sdp", sdp);
            if (candidate != null) {
                JSONObject ice = new JSONObject(); ice.put("candidate", candidate.sdp);
                ice.put("sdpMid", candidate.sdpMid); ice.put("sdpMLineIndex", candidate.sdpMLineIndex);
                data.put("candidate", ice);
            }
            JSONObject message = new JSONObject(); message.put("channel", "airlink:" + owner); message.put("data", data);
            JSONObject envelope = new JSONObject(); envelope.put("json", message);
            postJson("_realtime/send", envelope, token);
        } catch (Exception e) { android.util.Log.w("AirLink", "Camera signaling send failed", e); }});
    }

    private void sendAudioRealtimeSignal(String type, String sdp, org.webrtc.IceCandidate candidate) {
        final String token=prefs.getString("device_token",""), owner=ownerUserId, device=pairedDeviceId;
        if(token.isEmpty()||owner.isEmpty()||device.isEmpty())return;
        network.execute(()->{try{
            JSONObject data=new JSONObject();data.put("deviceId",device);data.put("kind","audio-signal");data.put("type",type);
            if(sdp!=null)data.put("sdp",sdp);
            if(candidate!=null){JSONObject ice=new JSONObject();ice.put("candidate",candidate.sdp);ice.put("sdpMid",candidate.sdpMid);ice.put("sdpMLineIndex",candidate.sdpMLineIndex);data.put("candidate",ice);}
            JSONObject message=new JSONObject();message.put("channel","airlink:"+owner);message.put("data",data);
            JSONObject envelope=new JSONObject();envelope.put("json",message);postJson("_realtime/send",envelope,token);
        }catch(Exception e){android.util.Log.w("AirLink","Audio signaling send failed",e);}});
    }

    private void sendScreenRealtimeSignal(String type, String sdp, org.webrtc.IceCandidate candidate) {
        final String token = prefs.getString("device_token", "");
        final String owner = ownerUserId;
        final String device = pairedDeviceId;
        if (token.isEmpty() || owner.isEmpty() || device.isEmpty()) return;
        network.execute(() -> { try {
            JSONObject data = new JSONObject(); data.put("deviceId", device); data.put("kind", "screen-signal"); data.put("type", type);
            if (sdp != null) data.put("sdp", sdp);
            if (candidate != null) {
                JSONObject ice = new JSONObject(); ice.put("candidate", candidate.sdp);
                ice.put("sdpMid", candidate.sdpMid); ice.put("sdpMLineIndex", candidate.sdpMLineIndex);
                data.put("candidate", ice);
            }
            JSONObject message = new JSONObject(); message.put("channel", "airlink:" + owner); message.put("data", data);
            JSONObject envelope = new JSONObject(); envelope.put("json", message);
            postJson("_realtime/send", envelope, token);
        } catch (Exception e) { android.util.Log.w("AirLink", "Screen signaling send failed", e); }});
    }

    private List<org.webrtc.PeerConnection.IceServer> fetchIceServers(String token) throws Exception {
        JSONObject config = getJson("device/turn-config", token);
        JSONArray entries = config.optJSONArray("iceServers");
        List<org.webrtc.PeerConnection.IceServer> servers = new ArrayList<>();
        if (entries != null) {
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.optJSONObject(i);
                if (entry == null) continue;
                List<String> urls = new ArrayList<>();
                Object rawUrls = entry.opt("urls");
                if (rawUrls instanceof String) urls.add((String) rawUrls);
                else if (rawUrls instanceof JSONArray) {
                    JSONArray values = (JSONArray) rawUrls;
                    for (int j = 0; j < values.length(); j++) {
                        String value = values.optString(j, "");
                        if (!value.isEmpty()) urls.add(value);
                    }
                }
                String username = entry.optString("username", "");
                String credential = entry.optString("credential", "");
                for (String url : urls) {
                    org.webrtc.PeerConnection.IceServer.Builder builder =
                        org.webrtc.PeerConnection.IceServer.builder(url);
                    if (!username.isEmpty()) builder.setUsername(username);
                    if (!credential.isEmpty()) builder.setPassword(credential);
                    servers.add(builder.createIceServer());
                }
            }
        }
        if (servers.isEmpty()) {
            servers.add(org.webrtc.PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        }
        return servers;
    }

    private void startRemoteAudioStream() {
        if(!prefs.getBoolean("allow_remote_audio",false)){if(audioStatus!=null)audioStatus.setText("Microphone consent is OFF. Enable it on this phone first.");return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO_REQUEST);
            if(audioStatus!=null)audioStatus.setText("Android microphone permission requested. Allow it to start live audio.");return;
        }
        if(ownerUserId.isEmpty()||pairedDeviceId.isEmpty()){if(audioStatus!=null)audioStatus.setText("Secure device session is loading. Try again in a moment.");loadDeviceSession(prefs.getString("device_token",""));return;}
        if(remoteAudioStarting)return;
        stopRemoteAudioStream(false);
        remoteAudioStarting=true;
        final int generation=++audioStartGeneration;
        final String token=prefs.getString("device_token","");
        if(audioStatus!=null)audioStatus.setText("Loading secure network relay settings…");
        network.execute(()->{
            try{
                List<org.webrtc.PeerConnection.IceServer> iceServers=fetchIceServers(token);
                runOnUiThread(()->{
                    if(generation!=audioStartGeneration||isFinishing())return;
                    remoteAudioStarting=false;
                    remoteAudioStreamer=new WebRtcAudioStreamer(this,new WebRtcAudioStreamer.Listener(){
                        @Override public void onSignal(String type,String sdp,org.webrtc.IceCandidate candidate){sendAudioRealtimeSignal(type,sdp,candidate);}
                        @Override public void onState(String state){runOnUiThread(()->{if(audioStatus!=null)audioStatus.setText("LIVE MICROPHONE • "+state+" • AirLink open; Android mic indicator visible.");});}
                        @Override public void onError(String message){runOnUiThread(()->{if(audioStatus!=null)audioStatus.setText("Audio stream error: "+message);});}
                    },iceServers);
                    remoteAudioStreamer.start();

                    if(audioStatus!=null)audioStatus.setText("Starting microphone stream. Android microphone privacy indicator will remain visible.");
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(generation!=audioStartGeneration)return;
                    remoteAudioStarting=false;
                    if(audioStatus!=null)audioStatus.setText("Could not load network relay settings: "+e.getMessage());
                });
            }
        });
    }

    private void stopRemoteAudioStream(boolean announce) {
        audioStartGeneration++;
        remoteAudioStarting=false;
        if(remoteAudioStreamer!=null){if(announce)sendAudioRealtimeSignal("ended",null,null);remoteAudioStreamer.stop();remoteAudioStreamer=null;}

        if(audioStatus!=null)audioStatus.setText("Microphone stream OFF.");
    }

    private void handleAudioSignalCommand(String commandId,String command,String token) {
        try{
            JSONObject signal=new JSONObject(command.substring("audio_signal:".length()));
            String type=signal.optString("type");
            if("answer".equals(type)){if(remoteAudioStreamer!=null)remoteAudioStreamer.setRemoteAnswer(signal.optString("sdp",""));}
            else if("candidate".equals(type)&&signal.has("candidate")){JSONObject ice=signal.getJSONObject("candidate");if(remoteAudioStreamer!=null)remoteAudioStreamer.addRemoteCandidate(ice.isNull("sdpMid")?null:ice.optString("sdpMid"),ice.optInt("sdpMLineIndex",0),ice.optString("candidate",""));}
            else if("stop".equals(type))runOnUiThread(()->stopRemoteAudioStream(false));
            acknowledgeOwnerCommand(commandId,"acknowledged","Audio signaling message processed: "+type,token);
        }catch(Exception e){acknowledgeOwnerCommand(commandId,"rejected","Invalid audio signaling message: "+e.getMessage(),token);}
    }

    private void startRemoteScreenStream(Intent projectionData) {
        if (projectionData == null) {
            if (screenStatus != null) screenStatus.setText("Android screen-capture approval data is missing.");
            return;
        }
        if (prefs.getString("device_token", "").isEmpty()) {
            if (screenStatus != null) screenStatus.setText("Pair this phone before sharing its screen.");
            return;
        }
        if (ownerUserId.isEmpty() || pairedDeviceId.isEmpty()) {
            if (screenStatus != null) screenStatus.setText("Secure device session is loading. Please retry screen sharing.");
            loadDeviceSession(prefs.getString("device_token", ""));
            return;
        }
        try {
            Intent service = new Intent(this, AirLinkScreenCaptureService.class);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) startForegroundService(service);
            else startService(service);
        } catch (Exception e) {
            if (screenStatus != null) screenStatus.setText("Could not start visible screen-sharing notification: " + e.getMessage());
            return;
        }
        final String token = prefs.getString("device_token", "");
        if (screenStatus != null) screenStatus.setText("Android approved. Preparing secure screen connection…");
        network.execute(() -> {
            try {
                List<org.webrtc.PeerConnection.IceServer> iceServers = fetchIceServers(token);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    remoteScreenStreamer = new WebRtcScreenStreamer(this, new WebRtcScreenStreamer.Listener() {
                        @Override public void onSignal(String type, String sdp, org.webrtc.IceCandidate candidate) {
                            sendScreenRealtimeSignal(type, sdp, candidate);
                        }
                        @Override public void onState(String state) {
                            runOnUiThread(() -> {
                                if (screenStatus != null) screenStatus.setText("SCREEN SHARING ACTIVE • " + state + " • Android capture indicator and AirLink notification visible.");
                                if (state != null && state.contains("stopped by the system")) stopRemoteScreenStream(true);
                            });
                        }
                        @Override public void onError(String message) {
                            runOnUiThread(() -> { if (screenStatus != null) screenStatus.setText("Screen stream error: " + message); stopRemoteScreenStream(true); });
                        }
                    }, iceServers);
                    remoteScreenStreamer.start(projectionData);

                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (screenStatus != null) screenStatus.setText("Could not load screen network settings: " + e.getMessage());
                    stopRemoteScreenStream(true);
                });
            }
        });
    }

    private void stopRemoteScreenStream(boolean announce) {
        if (remoteScreenStreamer != null) {
            if (announce) sendScreenRealtimeSignal("ended", null, null);
            remoteScreenStreamer.stop();
            remoteScreenStreamer = null;
        }
        stopService(new Intent(this, AirLinkScreenCaptureService.class));

        if (screenStatus != null) screenStatus.setText("Screen sharing OFF. No screen is being captured.");
    }

    private void handleScreenSignalCommand(String commandId, String command, String token) {
        try {
            JSONObject signal = new JSONObject(command.substring("screen_signal:".length()));
            String type = signal.optString("type");
            if ("answer".equals(type)) {
                if (remoteScreenStreamer != null) remoteScreenStreamer.setRemoteAnswer(signal.optString("sdp", ""));
            } else if ("candidate".equals(type) && signal.has("candidate")) {
                JSONObject ice = signal.getJSONObject("candidate");
                if (remoteScreenStreamer != null) remoteScreenStreamer.addRemoteCandidate(
                    ice.isNull("sdpMid") ? null : ice.optString("sdpMid"),
                    ice.optInt("sdpMLineIndex", 0), ice.optString("candidate", ""));
            } else if ("stop".equals(type)) {
                runOnUiThread(() -> stopRemoteScreenStream(false));
            }
            acknowledgeOwnerCommand(commandId, "acknowledged", "Screen signaling message processed: " + type, token);
        } catch (Exception e) {
            acknowledgeOwnerCommand(commandId, "rejected", "Invalid screen signaling message: " + e.getMessage(), token);
        }
    }

    private void startRemoteCameraStream() {
        if (!prefs.getBoolean("allow_remote_camera", false)) { cameraStatus.setText("Camera consent is OFF. Enable it on this phone first."); return; }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST);
            cameraStatus.setText("Android camera permission requested. Allow it to start the live stream."); return;
        }
        if (ownerUserId.isEmpty() || pairedDeviceId.isEmpty()) { cameraStatus.setText("Secure device session is loading. Try again in a moment."); loadDeviceSession(prefs.getString("device_token", "")); return; }
        if (remoteCameraStarting) return;
        stopRemoteCameraStream(false);
        remoteCameraStarting = true;
        final int generation = ++cameraStartGeneration;
        final String token = prefs.getString("device_token", "");
        cameraStatus.setText("Loading secure network relay settings…");
        network.execute(() -> {
            try {
                List<org.webrtc.PeerConnection.IceServer> iceServers = fetchIceServers(token);
                runOnUiThread(() -> {
                    if (generation != cameraStartGeneration || isFinishing()) return;
                    remoteCameraStarting = false;
                    remoteCameraStreamer = new WebRtcCameraStreamer(this, new WebRtcCameraStreamer.Listener() {
                        @Override public void onSignal(String type, String sdp, org.webrtc.IceCandidate candidate) { sendCameraRealtimeSignal(type, sdp, candidate); }
                        @Override public void onState(String state) { runOnUiThread(() -> { if (cameraStatus != null) cameraStatus.setText("LIVE CAMERA STREAM • " + state + " • AirLink open; Android privacy indicator visible."); }); }
                        @Override public void onError(String message) { runOnUiThread(() -> { if (cameraStatus != null) cameraStatus.setText("Camera stream error: " + message); }); }
                    }, iceServers);
                    remoteCameraStreamer.start();

                    cameraStatus.setText("Starting camera stream. Android camera privacy indicator will remain visible.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (generation != cameraStartGeneration) return;
                    remoteCameraStarting = false;
                    cameraStatus.setText("Could not load network relay settings: " + e.getMessage());
                });
            }
        });
    }

    private void stopRemoteCameraStream(boolean announce) {
        cameraStartGeneration++;
        remoteCameraStarting = false;

        if (remoteCameraStreamer != null) {
            if (announce) sendCameraRealtimeSignal("ended", null, null);
            remoteCameraStreamer.stop(); remoteCameraStreamer = null;
        }
    }

    private void handleCameraSignalCommand(String commandId, String command, String token) {
        try {
            String raw = command.substring("camera_signal:".length());
            JSONObject signal = new JSONObject(raw);
            String type = signal.optString("type");
            if ("answer".equals(type)) {
                if (remoteCameraStreamer != null) remoteCameraStreamer.setRemoteAnswer(signal.optString("sdp", ""));
            } else if ("candidate".equals(type) && signal.has("candidate")) {
                JSONObject ice = signal.getJSONObject("candidate");
                if (remoteCameraStreamer != null) remoteCameraStreamer.addRemoteCandidate(ice.isNull("sdpMid") ? null : ice.optString("sdpMid"), ice.optInt("sdpMLineIndex", 0), ice.optString("candidate", ""));
            } else if ("stop".equals(type)) {
                runOnUiThread(() -> stopRemoteCameraStream(false));
            }
            acknowledgeOwnerCommand(commandId, "acknowledged", "Camera signaling message processed: " + type, token);
        } catch (Exception e) {
            acknowledgeOwnerCommand(commandId, "rejected", "Invalid camera signaling message: " + e.getMessage(), token);
        }
    }

    private void pollOwnerCommands() {
        final String token=prefs.getString("device_token","");
        if(token.isEmpty() || !commandPollInFlight.compareAndSet(false, true))return;
        network.execute(()->{try{
            JSONObject response=getJson("device/commands",token);
            JSONArray commands=response.optJSONArray("commands");if(commands==null)return;
            for(int i=0;i<commands.length();i++){
                JSONObject item=commands.getJSONObject(i);
                String commandId=item.optString("id"), command=item.optString("command");
                if (command.startsWith("screen_signal:")) {
                    handleScreenSignalCommand(commandId, command, token);
                    continue;
                }
                if (command.startsWith("audio_signal:")) {
                    handleAudioSignalCommand(commandId, command, token);
                    continue;
                }
                if (command.startsWith("camera_signal:")) {
                    handleCameraSignalCommand(commandId, command, token);
                    continue;
                }
                if ("screen_start".equals(command)) {
                    runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Screen sharing request")
                        .setMessage("The dashboard is requesting to view this phone's screen. If you accept, Android will show its own screen-capture approval prompt and a persistent AirLink notification. Everything visible on your screen may be shared. You can stop at any time.")
                        .setPositiveButton("Continue to Android approval", (dialog, which) -> requestScreenShare(commandId, token))
                        .setNegativeButton("Deny", (dialog, which) -> acknowledgeOwnerCommand(commandId, "rejected", "Phone owner denied screen sharing; nothing was captured.", token))
                        .setOnCancelListener(dialog -> acknowledgeOwnerCommand(commandId, "rejected", "Screen sharing request dismissed; nothing was captured.", token))
                        .show());
                    continue;
                }
                if ("screen_stop".equals(command)) {
                    runOnUiThread(() -> stopRemoteScreenStream(true));
                    acknowledgeOwnerCommand(commandId, "acknowledged", "Screen sharing stopped by phone command.", token);
                    continue;
                }
                if("audio_start".equals(command)) {
                    runOnUiThread(()->new AlertDialog.Builder(this)
                        .setTitle("Microphone sharing request")
                        .setMessage("The dashboard owner is requesting live microphone audio. Accept only if you want your live audio shared. Android microphone permission and the visible microphone privacy indicator will remain active. You can stop at any time.")
                        .setPositiveButton("Accept & start audio",(dialog,which)->{
                            if(!prefs.getBoolean("allow_remote_audio",false))prefs.edit().putBoolean("allow_remote_audio",true).apply();
                            startRemoteAudioStream();
                            acknowledgeOwnerCommand(commandId,"acknowledged","Phone owner explicitly accepted visible live microphone audio.",token);
                        })
                        .setNegativeButton("Deny",(dialog,which)->acknowledgeOwnerCommand(commandId,"rejected","Phone owner denied microphone request; microphone stayed off.",token))
                        .setOnCancelListener(dialog->acknowledgeOwnerCommand(commandId,"rejected","Microphone request dismissed; microphone stayed off.",token))
                        .show());
                    continue;
                }
                if("audio_stop".equals(command)) {
                    runOnUiThread(()->stopRemoteAudioStream(true));
                    acknowledgeOwnerCommand(commandId,"acknowledged","Microphone stream stopped.",token);
                    continue;
                }
                if("camera_start".equals(command)) {
                    runOnUiThread(()->new AlertDialog.Builder(this)
                        .setTitle("Camera sharing request")
                        .setMessage("The dashboard owner is requesting a live camera session. Choose Accept to start video streaming while AirLink stays visibly open. Android camera privacy indicator remains visible; Stop is always available on this phone.")
                        .setPositiveButton("Accept & start preview",(dialog,which)->{
                            if(!prefs.getBoolean("allow_remote_camera",false)) {
                                prefs.edit().putBoolean("allow_remote_camera",true).apply();
                            }
                            startRemoteCameraStream();
                            acknowledgeOwnerCommand(commandId,"acknowledged","Phone owner explicitly accepted; starting visible WebRTC camera stream.",token);
                        })
                        .setNegativeButton("Deny",(dialog,which)->acknowledgeOwnerCommand(commandId,"rejected","Phone owner denied camera request; camera stayed off.",token))
                        .setOnCancelListener(dialog->acknowledgeOwnerCommand(commandId,"rejected","Request dismissed; camera stayed off.",token))
                        .show());
                    continue;
                }
                if("device_lock".equals(command)) {
                    runOnUiThread(()->new AlertDialog.Builder(this)
                        .setTitle("Remote screen lock request")
                        .setMessage("Your AirLink dashboard is asking to lock this phone now. Continue only if you recognize and approve this request. Android may ask you to enable its official Device Admin permission first.")
                        .setPositiveButton("Approve & continue",(dialog,which)->lockPhoneScreenAfterConfirmation(commandId,token))
                        .setNegativeButton("Cancel",(dialog,which)->acknowledgeOwnerCommand(commandId,"rejected","Phone owner cancelled the screen-lock request.",token))
                        .setOnCancelListener(dialog->acknowledgeOwnerCommand(commandId,"rejected","Screen-lock request dismissed by phone owner.",token))
                        .show());
                    continue;
                }
                if("flash_on".equals(command)) {
                    runOnUiThread(()->setFlashlight(true));
                    acknowledgeOwnerCommand(commandId,"acknowledged","Flashlight ON command received; phone hardware result is shown in AirLink.",token);
                    continue;
                }
                if("flash_off".equals(command)) {
                    runOnUiThread(()->setFlashlight(false));
                    acknowledgeOwnerCommand(commandId,"acknowledged","Flashlight OFF command received.",token);
                    continue;
                }
                if("camera_stop".equals(command)) {
                    runOnUiThread(()->{stopLocalCamera();stopRemoteCameraStream(true);setFlashlight(false);});
                    acknowledgeOwnerCommand(commandId,"acknowledged","Camera stream and flashlight stopped.",token);
                    continue;
                }
                boolean supported="status_ping".equals(command);
                JSONObject ack=new JSONObject();ack.put("commandId",commandId);
                ack.put("status",supported?"acknowledged":"rejected");
                JSONObject detail=new JSONObject();
                detail.put("message",supported?"Device is paired and polling commands.":"This feature is not installed on this phone yet; no media capture was started.");
                detail.put("command",command);ack.put("result",detail);
                postJson("device/command-ack",ack,token);
                if(!supported)runOnUiThread(()->{
                    if("screen_start".equals(command)&&screenStatus!=null)screenStatus.setText("Owner requested screen sharing, but the live screen service is not installed. Nothing was captured.");
                    if("audio_start".equals(command)&&pairStatus!=null)pairStatus.setText("Audio capture is not installed; microphone remains off.");
                });
            }
        }catch(Exception e){android.util.Log.w("AirLink","Command poll failed",e);}
        finally { commandPollInFlight.set(false); }});
    }

    private void acknowledgeOwnerCommand(String commandId,String status,String message,String token) {
        network.execute(()->{try{
            JSONObject ack=new JSONObject();ack.put("commandId",commandId);ack.put("status",status);
            JSONObject result=new JSONObject();result.put("message",message);ack.put("result",result);
            postJson("device/command-ack",ack,token);
        }catch(Exception e){android.util.Log.w("AirLink","Command acknowledgement failed",e);}});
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
        String code=codeInput.getText().toString().trim();
        if(!code.matches("[0-9]{8}")){pairStatus.setText("Enter the 8-digit code shown on your AirLink dashboard.");return;}
        pairStatus.setText("Connecting securely…");
        network.execute(()->{try{
            JSONObject b=new JSONObject();b.put("code",code);b.put("deviceName",android.os.Build.MODEL);
            b.put("deviceModel",android.os.Build.MODEL);b.put("osVersion",android.os.Build.VERSION.RELEASE);
            JSONObject result=postJson("pairing/claim",b,null);
            String token=result.optString("accessToken","");
            if(token.length()<32)throw new Exception("Server did not return a secure device token.");
            JSONObject session=getJson("device/session",token);
            String owner=session.optString("ownerUserId","");
            String device=session.optString("deviceId","");
            if(owner.isEmpty()||device.isEmpty())throw new Exception("Could not verify the new device session.");
            prefs.edit().putString("device_token",token).apply();
            ownerUserId=owner;pairedDeviceId=device;
            runOnUiThread(()->{
                codeInput.setVisibility(View.GONE);
                pairStatus.setText("Connected automatically • "+android.os.Build.MODEL+". Optional sharing remains OFF until you enable it.");
                startHeartbeatService();
                handler.removeCallbacks(commandPollLoop);handler.post(commandPollLoop);
            });
        }catch(Exception e){runOnUiThread(()->pairStatus.setText("Pairing failed: "+e.getMessage()));}});
    }

    private void connectApprovedToken() {
        String token=approvedTokenInput.getText().toString().trim();
        if(token.length()<24){pairStatus.setText("Paste the complete one-time token copied after dashboard approval.");return;}
        pairStatus.setText("Verifying owner-approved token…");
        network.execute(()->{try{
            JSONObject session=getJson("device/session",token);
            String owner=session.optString("ownerUserId","");
            String device=session.optString("deviceId","");
            if(owner.isEmpty() || device.isEmpty()) throw new Exception("Token is not linked to an approved device.");
            prefs.edit().putString("device_token",token).apply();
            ownerUserId=owner; pairedDeviceId=device;
            runOnUiThread(()->{
                codeInput.setVisibility(View.GONE);
                approvedTokenInput.setVisibility(View.GONE);
                pairStatus.setText("Owner-approved phone connected. Optional sharing remains OFF.");
                startHeartbeatService();
                handler.removeCallbacks(commandPollLoop); handler.post(commandPollLoop);
            });
        }catch(Exception e){runOnUiThread(()->pairStatus.setText("Token verification failed: "+e.getMessage()));}});
    }

    private void stopAllSharing() {
        stopLocationSharing();
        disableUsageSharing();
        disableNotificationSharing();
        stopLocalCamera();
        stopRemoteCameraStream(true);
        stopRemoteAudioStream(true);
        setFlashlight(false);
        stopRemoteScreenStream(true);
        if (screenStatus != null) screenStatus.setText("Screen sharing OFF. No screen stream is running.");
        if (photoStatus != null) photoStatus.setText("No photo transfer is active. Selected photos remain local.");
        refreshStatus();
        if (pairStatus != null) pairStatus.setText("All supported sharing switches are OFF. Device remains paired.");
    }


    private void disconnectDevice() {
        stopAllSharing();
        handler.removeCallbacks(heartbeatLoop);
        handler.removeCallbacks(commandPollLoop);
        stopService(new Intent(this, AirLinkHeartbeatService.class));
        prefs.edit()
            .remove("device_token")
            .putBoolean("allow_remote_camera", false)
            .putBoolean("allow_remote_audio", false)
            .apply();
        ownerUserId = "";
        pairedDeviceId = "";
        if (codeInput != null) codeInput.setVisibility(View.VISIBLE);
        if (approvedTokenInput != null) {
            approvedTokenInput.setVisibility(View.VISIBLE);
            approvedTokenInput.setText("");
        }
        if (pairStatus != null) pairStatus.setText("Disconnected on this phone. Ask the dashboard owner to revoke this device too.");
    }
    private void requestStatusNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 47);
        } else if (batteryStatus != null) {
            batteryStatus.setText("AirLink status notification permission is already available. The ongoing notice stays visible while the status service runs.");
        }
    }

    private void startHeartbeatService() {
        if (prefs == null || prefs.getString("device_token", "").isEmpty()) return;
        Intent service = new Intent(this, AirLinkHeartbeatService.class);
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) startForegroundService(service);
            else startService(service);
        } catch (Exception e) {
            android.util.Log.e("AirLink", "Could not start visible status service", e);
            if (pairStatus != null) pairStatus.setText("Background status sync could not start: " + e.getMessage());
        }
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
    private void refreshRemoteCameraStatus(TextView target) {
        if(target==null)return;
        target.setText(prefs.getBoolean("allow_remote_camera",false)
            ? "Camera consent: ON • No repeated AirLink consent popup. Android camera privacy indicator remains visible; camera works only while AirLink is visibly open."
            : "Camera consent: OFF until the phone user agrees here.");
    }

    private void startLocalCamera() {
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            localCameraPermissionPending = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_REQUEST);
            cameraStatus.setText("Camera permission maangi gayi hai. Allow karne ke baad local preview shuru hoga.");
            return;
        }
        cameraRequested = true;
        cameraPreview.setVisibility(View.VISIBLE);
        if(cameraPreview.getHolder().getSurface().isValid()) openLocalCamera();
    }
    @SuppressWarnings("deprecation")
    private void openLocalCamera() {
        if(!cameraRequested||previewCamera!=null)return;
        try {
            previewCamera=Camera.open();
            previewCamera.setDisplayOrientation(90);
            previewCamera.setPreviewDisplay(cameraPreview.getHolder());
            previewCamera.startPreview();
            cameraStatus.setText("LIVE PREVIEW ON • Is phone ki screen par. Stop button se band karein.");
        } catch(Exception e) {
            closeLocalCamera();
            cameraStatus.setText("Camera start nahi hua: "+e.getMessage());
        }
    }
    private void closeLocalCamera() {
        if(previewCamera!=null) {
            try {previewCamera.stopPreview();} catch(Exception ignored){}
            try {previewCamera.release();} catch(Exception ignored){}
            previewCamera=null;
        }
    }
    private void stopLocalCamera() {
        cameraRequested=false;
        closeLocalCamera();
        if(cameraPreview!=null)cameraPreview.setVisibility(View.GONE);
        if(cameraStatus!=null)cameraStatus.setText("Camera OFF. Koi preview nahi chal raha.");
    }
    private boolean isAirLinkDeviceAdminActive() {
        DevicePolicyManager manager=(DevicePolicyManager)getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName admin=new ComponentName(this,AirLinkAdminReceiver.class);
        return manager!=null && manager.isAdminActive(admin);
    }

    private void requestDeviceAdminForLock() {
        if(isAirLinkDeviceAdminActive()) { refreshPermissionGuide(); return; }
        ComponentName admin=new ComponentName(this,AirLinkAdminReceiver.class);
        Intent intent=new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
        intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,admin);
        intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "AirLink uses Android's official Device Admin permission only to lock this phone's screen after you approve a lock request. You can remove this access in Android settings.");
        startActivityForResult(intent,DEVICE_ADMIN_REQUEST);
    }

    private void confirmDeviceAdminSetup() {
        if (isAirLinkDeviceAdminActive()) { refreshPermissionGuide(); return; }
        new AlertDialog.Builder(this)
            .setTitle("Enable AirLink Device Admin?")
            .setMessage("This Android system permission lets AirLink lock this phone only after you approve a lock request. It does not give AirLink access to your screen contents, messages or files. You can deactivate it in Android settings.")
            .setPositiveButton("Continue to Android", (dialog, which) -> requestDeviceAdminForLock())
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void requestCameraPermissionForGuide() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            refreshPermissionGuide();
            if (cameraStatus != null) cameraStatus.setText("Camera permission is already granted. Camera remains OFF until you start it.");
            return;
        }
        permissionGuideCameraPending = true;
        requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST);
    }

    private void confirmMicrophonePermission() {
        new AlertDialog.Builder(this)
            .setTitle("Use microphone for AirLink audio?")
            .setMessage("Android microphone permission will be requested now. It is not needed for pairing or other features. The microphone stays OFF until a live audio session is explicitly started.")
            .setPositiveButton("Continue", (dialog, which) -> {
                prefs.edit().putBoolean("allow_remote_audio", true).apply();
                startRemoteAudioStream();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void openNotificationAccessSettings() {
        if (hasNotificationAccess()) { refreshPermissionGuide(); return; }
        try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); }
        catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private void refreshPermissionGuide() {
        if (permissionGuideStatus == null || prefs == null) return;
        boolean camera = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean location = hasLocationPermission();
        boolean microphone = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        String micState = microphone ? "Granted (used only when an audio session starts)" : "Not granted (requested only when audio is used)";
        permissionGuideStatus.setText(
            "Camera: " + (camera ? "Granted" : "Not granted") + "\\n" +
            "Location: " + (location ? "Granted" : "Not granted") + "\\n" +
            "Microphone: " + micState + "\\n" +
            "Notifications: " + (hasNotificationAccess() ? "Notification Access granted" : "Open Android Notification Access settings") + "\\n" +
            "Screen sharing: Android confirmation is required for each session" + "\\n" +
            "Device Admin: " + (isAirLinkDeviceAdminActive() ? "Enabled" : "Not enabled") + "\\n\n" +
            "No permission is silently enabled. Camera, microphone and screen sharing remain OFF until their own start/approval flow."
        );
    }

    private void lockPhoneScreenAfterConfirmation(String commandId,String token) {
        if(!isAirLinkDeviceAdminActive()) {
            requestDeviceAdminForLock();
            acknowledgeOwnerCommand(commandId,"rejected",
                "Android Device Admin is not enabled. The phone owner was shown Android's activation screen; enable it and send the lock request again.",token);
            return;
        }
        try {
            DevicePolicyManager manager=(DevicePolicyManager)getSystemService(DEVICE_POLICY_SERVICE);
            manager.lockNow();
            acknowledgeOwnerCommand(commandId,"acknowledged","Phone owner confirmed the request and Android locked the screen.",token);
        } catch(Exception e) {
            acknowledgeOwnerCommand(commandId,"rejected","Android could not lock the screen: "+e.getMessage(),token);
        }
    }

    private void setFlashlight(boolean enabled) {
        try {
            if(cameraManager==null)cameraManager=(CameraManager)getSystemService(CAMERA_SERVICE);
            if(torchCameraId==null) {
                for(String id:cameraManager.getCameraIdList()) {
                    android.hardware.camera2.CameraCharacteristics info=cameraManager.getCameraCharacteristics(id);
                    Boolean available=info.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer facing=info.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                    if(Boolean.TRUE.equals(available)&&facing!=null&&facing==android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK){torchCameraId=id;break;}
                }
            }
            if(torchCameraId==null){cameraStatus.setText("Is phone par flashlight available nahi.");return;}
            cameraManager.setTorchMode(torchCameraId,enabled);
            cameraStatus.setText("Camera preview: "+(cameraRequested?"ON":"OFF")+" • Flashlight: "+(enabled?"ON":"OFF"));
        } catch(Exception e) {cameraStatus.setText("Flashlight control issue: "+e.getMessage());}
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
        notificationStatus.setText("ON. App name and notification time sync; private title/message previews remain OFF by default.");
    }
    private void enableNotificationContent() {
        if (!prefs.getBoolean("share_notifications", false)) {
            notificationStatus.setText("Start notification sync first. Private previews remain OFF until separately enabled.");
            return;
        }
        prefs.edit().putBoolean("share_notification_content",true).apply();
        notificationStatus.setText("Private notification titles and message previews are ON. Only use this if the phone owner explicitly wants message content shared.");
    }
    private void disableNotificationContent() {
        prefs.edit().putBoolean("share_notification_content",false).apply();
        notificationStatus.setText("Private notification titles and message previews are OFF. Metadata sync can continue.");
    }
    private void disableNotificationSharing() {
        prefs.edit().putBoolean("share_notifications",false).putBoolean("share_notification_content",false).apply();
        notificationStatus.setText("OFF. Notification metadata and private previews are no longer uploaded.");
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
    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
        return pm!=null && (android.os.Build.VERSION.SDK_INT<23 || pm.isIgnoringBatteryOptimizations(getPackageName()));
    }
    private void requestBatteryExemption() {
        if(android.os.Build.VERSION.SDK_INT<23){refreshBatteryStatus();return;}
        if(isIgnoringBatteryOptimizations()){refreshBatteryStatus();return;}
        try {
            Intent intent=new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:"+getPackageName()));
            startActivity(intent);
        } catch(Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }
    private void refreshBatteryStatus() {
        if(batteryStatus!=null) batteryStatus.setText(isIgnoringBatteryOptimizations()?
            "Battery optimization exemption is enabled. Android may still limit background activity.":
            "Battery optimization is active. You can review the optional Android system setting above.");
    }
    private TextView batteryStatus;

    private void refreshStatus() {
        refreshBatteryStatus();
        if(locationStatus!=null)locationStatus.setText(hasLocationPermission()?"Location permission granted. Sharing is "+(shareLocation?"ON":"OFF")+".":"Location permission not granted.");
        if(usageStatus!=null)usageStatus.setText(hasUsageAccess()?getTodayUsage():"Usage access is off. Enable it to view on-device usage.");
        if(notificationStatus!=null)notificationStatus.setText("Android access: "+(hasNotificationAccess()?"Granted":"Not granted")+" • Sync: "+(prefs.getBoolean("share_notifications",false)?"ON":"OFF")+" • Private previews: "+(prefs.getBoolean("share_notification_content",false)?"ON":"OFF"));
    }
    private void choosePhoto() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i,PHOTO_REQUEST);
    }
    private void requestScreenShare() {
        requestScreenShare("", prefs.getString("device_token", ""));
    }
    private void requestScreenShare(String commandId, String token) {
        pendingScreenCommandId = commandId == null ? "" : commandId;
        pendingScreenCommandToken = token == null ? "" : token;
        MediaProjectionManager manager = (MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
        if (manager != null) {
            if (screenStatus != null) screenStatus.setText("Waiting for Android system screen-capture approval…");
            startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_SHARE_REQUEST);
        } else {
            if (screenStatus != null) screenStatus.setText("Android screen capture is not available on this device.");
            if (!pendingScreenCommandId.isEmpty()) acknowledgeOwnerCommand(pendingScreenCommandId, "rejected", "MediaProjection is unavailable.", pendingScreenCommandToken);
        }
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==LOCATION_REQUEST)refreshStatus();
        if(r==LOCATION_REQUEST || r==CAMERA_REQUEST || r==AUDIO_REQUEST)refreshPermissionGuide();
        if(r==CAMERA_REQUEST){
            if (permissionGuideCameraPending) {
                permissionGuideCameraPending = false;
                if (cameraStatus != null) cameraStatus.setText(g.length>0 && g[0]==PackageManager.PERMISSION_GRANTED ? "Camera permission granted. Camera remains OFF until you start a session." : "Camera permission denied. Camera remains OFF.");
                refreshPermissionGuide();
            } else if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED){
                if(localCameraPermissionPending){
                    localCameraPermissionPending = false;
                    cameraRequested = true;
                    cameraPreview.setVisibility(View.VISIBLE);
                    if(cameraPreview.getHolder().getSurface().isValid())openLocalCamera();
                }else startRemoteCameraStream();
            }else {
                localCameraPermissionPending = false;
                cameraRequested=false;
                if(cameraStatus!=null)cameraStatus.setText("Camera permission denied. Camera remains OFF.");
            }
        }
        if(r==AUDIO_REQUEST){if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)startRemoteAudioStream();else if(audioStatus!=null)audioStatus.setText("Microphone permission denied. Live audio remains OFF.");}}
    @Override protected void onActivityResult(int r,int result,Intent data) {
        super.onActivityResult(r,result,data);
        if (r == DEVICE_ADMIN_REQUEST) refreshPermissionGuide();
        if(r==PHOTO_REQUEST&&result==RESULT_OK&&data!=null){Uri u=data.getData();if(u!=null){photoStatus.setText("A photo was selected locally. Upload/transfer is not implemented yet.");}}
        else if (r == SCREEN_SHARE_REQUEST) {
            String commandId = pendingScreenCommandId;
            String commandToken = pendingScreenCommandToken;
            pendingScreenCommandId = "";
            pendingScreenCommandToken = "";
            if (result == RESULT_OK && data != null) {
                if (!commandId.isEmpty()) acknowledgeOwnerCommand(commandId, "acknowledged", "Phone owner approved Android screen capture; starting visible live stream.", commandToken);
                startRemoteScreenStream(data);
            } else {
                if (screenStatus != null) screenStatus.setText("Screen sharing not approved; nothing was captured.");
                if (!commandId.isEmpty()) acknowledgeOwnerCommand(commandId, "rejected", "Android screen-capture approval was denied or cancelled.", commandToken);
            }
        }
    }
    @Override protected void onResume(){super.onResume();if(webView!=null)webView.onResume();refreshStatus();refreshPermissionGuide();if(!prefs.getString("device_token","").isEmpty()){startHeartbeatService();if(prefs.getBoolean("share_screen_time",false))syncDailyUsage();handler.removeCallbacks(commandPollLoop);handler.post(commandPollLoop);}}
    @Override protected void onPause(){stopLocalCamera();stopRemoteCameraStream(true);stopRemoteAudioStream(true);stopRemoteScreenStream(true);setFlashlight(false);if(webView!=null)webView.onPause();handler.removeCallbacks(heartbeatLoop);handler.removeCallbacks(commandPollLoop);if(locationManager!=null)try{locationManager.removeUpdates(locationListener);}catch(SecurityException ignored){}super.onPause();}
    @Override public void onBackPressed(){if(webView!=null&&webView.canGoBack())webView.goBack();else super.onBackPressed();}
    @Override protected void onDestroy(){handler.removeCallbacks(heartbeatLoop);stopRemoteCameraStream(true);stopRemoteAudioStream(true);stopRemoteScreenStream(true);if(webView!=null)webView.destroy();network.shutdown();super.onDestroy();}
}

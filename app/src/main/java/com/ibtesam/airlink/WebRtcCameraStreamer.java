package com.ibtesam.airlink;

import android.content.Context;
import org.webrtc.Camera1Enumerator;
import org.webrtc.CameraEnumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Foreground-only, video-only WebRTC sender. Caller must obtain visible user consent first. */
public final class WebRtcCameraStreamer {
    public interface Listener {
        void onSignal(String type, String sdp, IceCandidate candidate);
        void onState(String state);
        void onError(String message);
    }

    private final Context context;
    private final Listener listener;
    private final List<PeerConnection.IceServer> configuredIceServers;
    private EglBase egl;
    private PeerConnectionFactory factory;
    private PeerConnection peer;
    private CameraVideoCapturer capturer;
    private SurfaceTextureHelper textureHelper;
    private VideoSource videoSource;
    private VideoTrack videoTrack;
    // ICE candidates can arrive before the dashboard answer is installed.
    private final List<IceCandidate> pendingRemoteCandidates = new ArrayList<>();
    private boolean stopped = true;

    public WebRtcCameraStreamer(Context context, Listener listener, List<PeerConnection.IceServer> iceServers) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.configuredIceServers = iceServers == null ? new ArrayList<>() : new ArrayList<>(iceServers);
    }

    public void start() {
        if (!stopped) return;
        stopped = false;
        try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions());
            egl = EglBase.create();
            PeerConnectionFactory.Options options = new PeerConnectionFactory.Options();
            factory = PeerConnectionFactory.builder()
                .setOptions(options)
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(), true, true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext()))
                .createPeerConnectionFactory();

            CameraEnumerator enumerator = new Camera1Enumerator(false);
            String cameraName = null;
            for (String name : enumerator.getDeviceNames()) {
                if (enumerator.isFrontFacing(name)) { cameraName = name; break; }
            }
            if (cameraName == null) {
                for (String name : enumerator.getDeviceNames()) {
                    if (enumerator.isBackFacing(name)) { cameraName = name; break; }
                }
            }
            if (cameraName == null) throw new IllegalStateException("No usable camera found.");
            capturer = enumerator.createCapturer(cameraName, null);
            if (capturer == null) throw new IllegalStateException("Could not open the selected camera.");

            textureHelper = SurfaceTextureHelper.create("AirLinkCameraCapture", egl.getEglBaseContext());
            videoSource = factory.createVideoSource(capturer.isScreencast());
            capturer.initialize(textureHelper, context, videoSource.getCapturerObserver());
            capturer.startCapture(640, 480, 20);
            videoTrack = factory.createVideoTrack("airlink-camera", videoSource);
            videoTrack.setEnabled(true);

            List<PeerConnection.IceServer> iceServers = new ArrayList<>(configuredIceServers);
            if (iceServers.isEmpty()) {
                iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
            }
            PeerConnection.RTCConfiguration config = new PeerConnection.RTCConfiguration(iceServers);
            config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
            peer = factory.createPeerConnection(config, new PeerConnection.Observer() {
                @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
                @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
                    listener.onState("ICE " + state.name());
                }
                @Override public void onStandardizedIceConnectionChange(PeerConnection.IceConnectionState state) {}
                @Override public void onConnectionChange(PeerConnection.PeerConnectionState state) {
                    listener.onState("Connection " + state.name());
                }
                @Override public void onIceConnectionReceivingChange(boolean receiving) {}
                @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
                @Override public void onIceCandidate(IceCandidate candidate) {
                    listener.onSignal("candidate", null, candidate);
                }
                @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
                @Override public void onAddStream(org.webrtc.MediaStream stream) {}
                @Override public void onRemoveStream(org.webrtc.MediaStream stream) {}
                @Override public void onDataChannel(org.webrtc.DataChannel channel) {}
                @Override public void onRenegotiationNeeded() {}
                @Override public void onAddTrack(org.webrtc.RtpReceiver receiver, org.webrtc.MediaStream[] streams) {}
            });
            if (peer == null) throw new IllegalStateException("Could not create WebRTC peer connection.");
            peer.addTrack(videoTrack, Collections.singletonList("airlink-stream"));
            MediaConstraints constraints = new MediaConstraints();
            peer.createOffer(new SdpObserver() {
                @Override public void onCreateSuccess(SessionDescription description) {
                    peer.setLocalDescription(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription ignored) {
                            listener.onSignal("offer", description.description, null);
                            listener.onState("Offer sent; waiting for dashboard answer");
                        }
                        @Override public void onSetSuccess() {}
                        @Override public void onCreateFailure(String error) { listener.onError(error); }
                        @Override public void onSetFailure(String error) { listener.onError(error); }
                    }, description);
                }
                @Override public void onSetSuccess() {}
                @Override public void onCreateFailure(String error) { listener.onError(error); }
                @Override public void onSetFailure(String error) { listener.onError(error); }
            }, constraints);
        } catch (Exception e) {
            stop();
            listener.onError(e.getMessage() == null ? "Camera stream initialization failed." : e.getMessage());
        }
    }

    public void setRemoteAnswer(String sdp) {
        if (peer == null || sdp == null) return;
        peer.setRemoteDescription(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription value) {}
            @Override public void onSetSuccess() {
                List<IceCandidate> queued = new ArrayList<>(pendingRemoteCandidates);
                pendingRemoteCandidates.clear();
                for (IceCandidate candidate : queued) {
                    if (peer != null) peer.addIceCandidate(candidate);
                }
                listener.onState("Dashboard answer received");
            }
            @Override public void onCreateFailure(String error) { listener.onError(error); }
            @Override public void onSetFailure(String error) { listener.onError(error); }
        }, new SessionDescription(SessionDescription.Type.ANSWER, sdp));
    }

    public void addRemoteCandidate(String sdpMid, int sdpMLineIndex, String candidate) {
        if (peer != null && candidate != null) {
            IceCandidate value = new IceCandidate(sdpMid, sdpMLineIndex, candidate);
            if (peer.getRemoteDescription() != null) peer.addIceCandidate(value);
            else pendingRemoteCandidates.add(value);
        }
    }

    public void stop() {
        stopped = true;
        pendingRemoteCandidates.clear();
        try { if (capturer != null) capturer.stopCapture(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        if (peer != null) { peer.close(); peer = null; }
        if (videoTrack != null) { videoTrack.dispose(); videoTrack = null; }
        if (videoSource != null) { videoSource.dispose(); videoSource = null; }
        if (capturer != null) { capturer.dispose(); capturer = null; }
        if (textureHelper != null) { textureHelper.dispose(); textureHelper = null; }
        if (factory != null) { factory.dispose(); factory = null; }
        if (egl != null) { egl.release(); egl = null; }
    }
}

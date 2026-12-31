package com.tas.seniornet;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.Arrays;
import java.util.Collections;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.DataChannel;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.audio.JavaAudioDeviceModule;

/** The sound of one call, straight between the two phones and always encrypted (WebRTC). Used from the main thread. */
final class Talk {
    interface Events { void description(String sdp); void connected(); void lost(); }
    private static PeerConnectionFactory factory;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Events events;
    private PeerConnection pc;
    private AudioSource source;
    private AudioTrack mine;
    private org.webrtc.MediaStreamTrack theirs;
    private boolean told, muted, held;
    private final Runnable late = this::describe, gone;

    Talk(Context c, Events e) {
        events = e;
        gone = () -> { if (pc != null) events.lost(); };
        if (factory == null) {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(c.getApplicationContext()).createInitializationOptions());
            JavaAudioDeviceModule sound = JavaAudioDeviceModule.builder(c.getApplicationContext()).createAudioDeviceModule();
            factory = PeerConnectionFactory.builder().setAudioDeviceModule(sound).createPeerConnectionFactory();
            sound.release();
        }
        PeerConnection.RTCConfiguration r = new PeerConnection.RTCConfiguration(Arrays.asList(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()));
        r.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        r.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE;
        r.tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED;
        r.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE;
        pc = factory.createPeerConnection(r, new PeerConnection.Observer() {
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) { if (s == PeerConnection.IceGatheringState.COMPLETE) h.post(late); }
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) {}
            @Override public void onConnectionChange(PeerConnection.PeerConnectionState s) { h.post(() -> link(s)); } // includes the encryption, not only the route
            @Override public void onSignalingChange(PeerConnection.SignalingState s) {}
            @Override public void onIceConnectionReceivingChange(boolean b) {}
            @Override public void onIceCandidate(IceCandidate x) {}
            @Override public void onIceCandidatesRemoved(IceCandidate[] x) {}
            @Override public void onAddStream(MediaStream s) {}
            @Override public void onRemoveStream(MediaStream s) {}
            @Override public void onDataChannel(DataChannel d) {}
            @Override public void onRenegotiationNeeded() {}
            @Override public void onAddTrack(RtpReceiver r, MediaStream[] s) { h.post(() -> { if (pc != null && r.track() != null) { theirs = r.track(); theirs.setEnabled(!held); } }); }
        });
        if (pc == null) throw new IllegalStateException("no peer connection");
        MediaConstraints clean = new MediaConstraints();
        for (String k : new String[]{"googEchoCancellation", "googNoiseSuppression", "googAutoGainControl", "googHighpassFilter"}) clean.mandatory.add(new MediaConstraints.KeyValuePair(k, "true"));
        source = factory.createAudioSource(clean);
        mine = factory.createAudioTrack("voice", source);
        pc.addTrack(mine, Collections.singletonList("call"));
    }

    private void link(PeerConnection.PeerConnectionState s) {
        if (pc == null) return;
        h.removeCallbacks(gone);
        switch (s) {
            case CONNECTED: events.connected(); break;
            case DISCONNECTED: h.postDelayed(gone, 10_000); break; // often comes back by itself
            case FAILED: gone.run(); break;
            default:
        }
    }

    void offer() { pc.createOffer(new Step(), new MediaConstraints()); }

    void answer(String offer) {
        pc.setRemoteDescription(new Step() {
            @Override public void onSetSuccess() { h.post(() -> { if (pc != null) pc.createAnswer(new Step(), new MediaConstraints()); }); }
        }, new SessionDescription(SessionDescription.Type.OFFER, offer));
    }

    void answered(String sdp) { pc.setRemoteDescription(new Step(), new SessionDescription(SessionDescription.Type.ANSWER, sdp)); }

    /** Everything about this phone's addresses goes in one message; a moment is enough to find them. */
    private void describe() {
        h.removeCallbacks(late);
        if (told || pc == null || pc.getLocalDescription() == null) return;
        told = true;
        events.description(pc.getLocalDescription().description);
    }

    void mute(boolean m) { muted = m; tracks(); }
    /** Silent in both directions while another call is answered. */
    void hold(boolean on) { held = on; tracks(); }
    private void tracks() {
        if (mine != null) mine.setEnabled(!muted && !held);
        if (pc != null && theirs != null) theirs.setEnabled(!held);
    }

    void close() {
        h.removeCallbacksAndMessages(null);
        PeerConnection p = pc;
        pc = null;
        theirs = null;
        if (p != null) p.dispose();
        if (mine != null) mine.dispose();
        if (source != null) source.dispose();
        mine = null;
        source = null;
    }

    private class Step implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription d) { h.post(() -> { if (pc != null) { pc.setLocalDescription(new Step(), d); h.postDelayed(late, 3500); } }); }
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String s) { h.post(gone); }
        @Override public void onSetFailure(String s) { h.post(gone); }
    }
}

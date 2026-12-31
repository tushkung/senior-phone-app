package com.tas.seniorphone;

import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.VideoProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Main-thread view of the calls that Telecom reports. Telecom is the only source of truth. */
final class CallHub {
    private CallHub() {}
    static final List<Call> calls = new ArrayList<>();
    private static final Map<Call, Integer> ids = new WeakHashMap<>();
    private static int lastId;
    static SeniorInCallService service;
    static CallAudioState audio;
    static boolean lastFailed, lastBusy;
    static Runnable ui;

    static void changed() { if (ui != null) ui.run(); }

    static boolean busy() { return !calls.isEmpty(); }

    static Call find(int... states) {
        for (int s : states) for (Call c : calls) if (c.getState() == s) return c;
        return null;
    }

    /** What the screen should show: a ringing call wins, then the live one. */
    static Call top() {
        Call c = find(Call.STATE_RINGING, Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT,
            Call.STATE_PULLING_CALL, Call.STATE_NEW, Call.STATE_HOLDING, Call.STATE_DISCONNECTING);
        return c;
    }

    static String number(Call c) {
        if (c == null || c.getDetails() == null || c.getDetails().getHandle() == null) return "";
        String s = c.getDetails().getHandle().getSchemeSpecificPart();
        return s == null ? "" : s;
    }

    /** Commands act on the call that was on the button, and only while it still exists. */
    static void answer(Call c) {
        if (calls.contains(c) && c.getState() == Call.STATE_RINGING) { Diary.add("pressed answer"); c.answer(VideoProfile.STATE_AUDIO_ONLY); }
    }

    static void reject(Call c) {
        if (calls.contains(c) && c.getState() == Call.STATE_RINGING) { Diary.add("pressed refuse"); c.reject(false, null); }
    }

    static void end(Call c) {
        if (calls.contains(c) && c.getState() != Call.STATE_RINGING && c.getState() != Call.STATE_DISCONNECTED) { Diary.add("pressed hang up"); c.disconnect(); }
    }

    static void resume(Call c) {
        if (calls.contains(c) && c.getState() == Call.STATE_HOLDING) c.unhold();
    }

    /** A number that is never reused, so an old notification button can not reach a newer call. */
    static int id(Call c) {
        Integer n = ids.get(c);
        if (n == null) ids.put(c, n = ++lastId);
        return n;
    }

    static Call byId(int id) {
        for (Call c : calls) if (id(c) == id) return c;
        return null;
    }

    static boolean speakerOn() { return audio != null && audio.getRoute() == CallAudioState.ROUTE_SPEAKER; }

    static void toggleSpeaker() {
        if (service != null) service.setAudioRoute(speakerOn() ? CallAudioState.ROUTE_WIRED_OR_EARPIECE : CallAudioState.ROUTE_SPEAKER);
    }
}

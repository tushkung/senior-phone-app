package com.tas.seniorphone;

import android.telecom.Connection;
import android.telecom.DisconnectCause;
import com.tas.seniornet.Calls;

/** What Telecom sees of an internet call. */
final class NetConnection extends Connection {
    private final String id;
    private boolean over;

    NetConnection(String id) {
        this.id = id;
        setConnectionProperties(PROPERTY_SELF_MANAGED);
        setConnectionCapabilities(CAPABILITY_HOLD | CAPABILITY_SUPPORT_HOLD | CAPABILITY_MUTE);
        setAudioModeIsVoip(true);
    }

    private boolean mine() { return Calls.get() != null && Calls.get().id().equals(id); }

    @Override public void onAnswer() { if (mine()) Calls.get().answer(); }
    @Override public void onAnswer(int video) { onAnswer(); }
    @Override public void onReject() { if (mine()) Calls.get().end(); }
    @Override public void onDisconnect() { if (mine()) Calls.get().end(); }
    @Override public void onAbort() { onDisconnect(); }
    @Override public void onHold() { if (mine()) Calls.get().hold(true); setOnHold(); }
    @Override public void onUnhold() { if (mine()) Calls.get().hold(false); setActive(); }

    void over(Calls.End why) {
        if (over) return;
        over = true;
        setDisconnected(new DisconnectCause(why == Calls.End.BUSY ? DisconnectCause.BUSY : why == Calls.End.REFUSED ? DisconnectCause.REJECTED : why == Calls.End.MISSED ? DisconnectCause.MISSED : DisconnectCause.OTHER));
        destroy();
    }
}

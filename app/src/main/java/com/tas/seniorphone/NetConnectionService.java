package com.tas.seniorphone;

import android.telecom.Connection;
import android.telecom.ConnectionRequest;
import android.telecom.ConnectionService;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import com.tas.seniornet.Calls;

/** Telecom asks here for each internet call. */
public class NetConnectionService extends ConnectionService {
    /** Telecom hands the extras of an incoming call over as they were given: one level deeper. */
    private static String id(ConnectionRequest r) {
        android.os.Bundle x = r.getExtras(), in = x == null ? null : x.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS);
        return x == null ? "?" : x.getString("call", in == null ? "?" : in.getString("call", "?"));
    }
    private static int peer(ConnectionRequest r) { return r.getExtras() == null ? -1 : r.getExtras().getInt("peer", -1); }

    @Override public Connection onCreateOutgoingConnection(PhoneAccountHandle a, ConnectionRequest r) {
        int i = peer(r);
        if (i < 0) { Store.Person p = Store.get(this).byNumber(r.getAddress() == null ? "" : r.getAddress().getSchemeSpecificPart()); if (p != null) i = p.i; }
        if (peer(r) >= 0 && r.getExtras().getInt("wish") != NetLink.wish) return Connection.createFailedConnection(new DisconnectCause(DisconnectCause.OTHER)); // a newer press took its place
        Calls k = Calls.get();
        String id = k == null || i < 0 ? null : k.call(i);
        if (id == null) { // meanwhile he calls us, for example; then that call rings and nothing else is dialled
            if (peer(r) >= 0 && (k == null || k.state() == Calls.State.IDLE)) NetLink.refused(i, r.getExtras().getInt("wish"));
            return Connection.createFailedConnection(new DisconnectCause(DisconnectCause.OTHER));
        }
        NetConnection c = new NetConnection(id);
        c.setAddress(r.getAddress(), TelecomManager.PRESENTATION_ALLOWED);
        c.setDialing();
        NetLink.line = c;
        return c;
    }

    @Override public void onCreateOutgoingConnectionFailed(PhoneAccountHandle a, ConnectionRequest r) { int i = r == null ? -1 : peer(r); if (i >= 0) NetLink.refused(i, r.getExtras().getInt("wish")); }

    @Override public Connection onCreateIncomingConnection(PhoneAccountHandle a, ConnectionRequest r) {
        if (Calls.get() == null || Calls.get().state() != Calls.State.RINGING_HERE || !Calls.get().id().equals(id(r))) { Diary.add("net incoming is over"); return Connection.createFailedConnection(new DisconnectCause(DisconnectCause.MISSED)); }
        NetConnection c = new NetConnection(id(r));
        c.setAddress(android.net.Uri.fromParts("tel", Store.get(this).person(Calls.get().peer()).number, null), TelecomManager.PRESENTATION_ALLOWED);
        c.setRinging();
        NetLink.line = c;
        return c;
    }

    @Override public void onCreateIncomingConnectionFailed(PhoneAccountHandle a, ConnectionRequest r) { Diary.add("net incoming failed"); if (Calls.get() != null && Calls.get().id().equals(id(r))) Calls.get().end(); }
}

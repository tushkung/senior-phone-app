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
    private static int peer(ConnectionRequest r) { return r.getExtras() == null ? -1 : r.getExtras().getInt("peer", -1); }

    @Override public Connection onCreateOutgoingConnection(PhoneAccountHandle a, ConnectionRequest r) {
        int i = peer(r);
        if (i < 0) { Store.Person p = Store.get(this).byNumber(r.getAddress() == null ? "" : r.getAddress().getSchemeSpecificPart()); if (p != null) i = p.i; }
        NetConnection c = new NetConnection();
        c.setAddress(r.getAddress(), TelecomManager.PRESENTATION_ALLOWED);
        c.setDialing();
        NetLink.line = c;
        if (Calls.get() == null || i < 0 || !Calls.get().call(i)) {
            boolean waits = Calls.get() != null && Calls.get().state() != Calls.State.IDLE; // it started and reports its failure in a moment
            if (!waits) { NetLink.line = null; if (i >= 0) NetLink.refused(i); return Connection.createFailedConnection(new DisconnectCause(DisconnectCause.OTHER)); }
        }
        return c;
    }

    @Override public void onCreateOutgoingConnectionFailed(PhoneAccountHandle a, ConnectionRequest r) { int i = peer(r); if (i >= 0) NetLink.refused(i); }

    @Override public Connection onCreateIncomingConnection(PhoneAccountHandle a, ConnectionRequest r) {
        if (Calls.get() == null || Calls.get().state() != Calls.State.RINGING_HERE) return Connection.createFailedConnection(new DisconnectCause(DisconnectCause.MISSED));
        NetConnection c = new NetConnection();
        c.setAddress(android.net.Uri.fromParts("tel", Store.get(this).person(Calls.get().peer()).number, null), TelecomManager.PRESENTATION_ALLOWED);
        c.setRinging();
        NetLink.line = c;
        return c;
    }

    @Override public void onCreateIncomingConnectionFailed(PhoneAccountHandle a, ConnectionRequest r) { Diary.add("net incoming failed"); if (Calls.get() != null) Calls.get().end(); }
}

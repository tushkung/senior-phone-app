package com.tas.seniorphone;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import com.tas.seniornet.Calls;
import com.tas.seniornet.Pair;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Internet calls with the family app. They are handed to Android's Telecom like SIM calls, so the elder sees the same pages and buttons.
 * When the internet call does not come through, the SIM call follows by itself.
 */
final class NetLink implements Calls.Listener {
    private NetLink() {}
    private static final NetLink ME = new NetLink();
    private static final Handler H = new Handler(Looper.getMainLooper());
    static NetConnection line; // the call that Telecom knows
    private static Context app;
    private static long pending;

    static String server(Context c) { return App.debug ? Store.get(c).p.getString("server", "https://ntfy.sh") : "https://ntfy.sh"; }

    /** Reads the links and starts or stops listening. Safe to call often. */
    static void refresh(Context c) {
        app = c.getApplicationContext();
        Map<Integer, Pair> all = links(app);
        Calls k = Calls.get();
        if (k == null && all.isEmpty()) return;
        if (k == null) {
            k = Calls.start(app, true, server(app), ME);
            k.status = NetLink::how;
            k.ready = i -> !CallHub.busy() && Store.get(app).person(i).callable();
            account();
        }
        k.peers(server(app), all);
        poke(app, !all.isEmpty());
        if (all.isEmpty()) app.stopService(new Intent(app, LinkService.class)); else LinkService.show(app);
    }

    static Map<Integer, Pair> links(Context c) {
        Map<Integer, Pair> m = new LinkedHashMap<>();
        for (int i = 0; i < Store.PEOPLE; i++) {
            Pair p = Pair.parse(Store.get(c).p.getString("link" + i, ""));
            if (p != null) m.put(i, p);
        }
        return m;
    }

    static boolean linked(Context c, int i) { return Pair.parse(Store.get(c).p.getString("link" + i, "")) != null; }

    /** The code for this person; made the first time. */
    static String code(Context c, int i) {
        if (!linked(c, i) && !Store.get(c).p.edit().putString("link" + i, Pair.fresh().code()).commit()) return null;
        refresh(c);
        return Store.get(c).p.getString("link" + i, "");
    }

    static void unlink(Context c, int i) {
        Store.get(c).p.edit().remove("link" + i).commit();
        refresh(c);
    }

    static boolean online() { return Calls.get() != null && Calls.get().online(); }

    /** Now and then a look whether the connection still lives; it can die silently while the phone sleeps. */
    private static long next;
    private static void poke(Context c, boolean on) {
        PendingIntent p = PendingIntent.getBroadcast(c, 900, new Intent(c, BootReceiver.class).setAction("link"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager a = c.getSystemService(AlarmManager.class);
        long now = android.os.SystemClock.elapsedRealtime();
        if (on && next > now) return; // already set; opening the app often must not push it away
        next = on ? now + 900_000 : 0;
        if (on) a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 900_000, p); else a.cancel(p);
    }

    private static PhoneAccountHandle handle() { return new PhoneAccountHandle(new ComponentName(app, NetConnectionService.class), "net"); }

    private static void account() {
        try {
            app.getSystemService(TelecomManager.class).registerPhoneAccount(PhoneAccount.builder(handle(), "โทรผ่านเน็ต")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED).addSupportedUriScheme(PhoneAccount.SCHEME_TEL).build());
        } catch (RuntimeException e) { Diary.add("net account refused " + e.getClass().getSimpleName()); }
    }

    /** True when the internet call was started. False: use the SIM. */
    @android.annotation.SuppressLint("MissingPermission") // MANAGE_OWN_CALLS is enough for calls of this app
    static boolean call(Context c, Store.Person p) {
        if (android.os.SystemClock.elapsedRealtime() < pending) return true; // a second tap while the first is on its way
        wish++;
        Calls k = Calls.get();
        if (k == null || !k.linked(p.i) || !k.online() || k.state() != Calls.State.IDLE || CallHub.busy() || !mic(c)) return false;
        try {
            TelecomManager t = c.getSystemService(TelecomManager.class);
            if (!t.isOutgoingCallPermitted(handle())) return false;
            Bundle x = new Bundle(), own = new Bundle();
            x.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle());
            own.putInt("peer", p.i);
            own.putInt("wish", wish);
            x.putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, own);
            t.placeCall(Uri.fromParts("tel", p.number, null), x);
            pending = android.os.SystemClock.elapsedRealtime() + 4000;
            Diary.add("net dial asked");
            return true;
        } catch (RuntimeException e) { Diary.add("net dial failed " + e.getClass().getSimpleName()); return false; }
    }

    static boolean mic(Context c) { return c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED; }

    /** Telecom would not make the outgoing call: the SIM takes over. */
    static void refused(int peer, int asked) { Diary.add("net call refused by telecom"); if (asked == wish) sim(peer); }

    static int wish; // one SIM call at most for each press; a newer press makes older ones void
    private static void sim(int peer) { sim(peer, 0, ++wish); }

    private static void sim(int peer, int waited, int mine) {
        H.postDelayed(() -> {
            if (mine != wish || Calls.get() != null && Calls.get().state() != Calls.State.IDLE) return;
            Store.Person p = Store.get(app).person(peer);
            if (CallHub.busy() && waited < 8) { sim(peer, waited + 1, mine); return; } // Telecom still puts the first call away
            if (CallHub.busy() || !p.callable()) return;
            String why = Dialer.blocked(app);
            Diary.add("net call goes on by sim" + (why == null ? "" : ": not possible"));
            if (why != null || !Dialer.place(app, p.number)) { Voice.hint("โทรไม่ติด"); Trouble.tell(app, "คุณพ่อโทรหา " + Store.get(app).called(p.i) + " ไม่ติด ทั้งผ่านเน็ตและซิม", 0); }
        }, 500);
    }

    private static JSONObject how(int peer) {
        try { return new JSONObject().put("main", peer == Trouble.to(app)).put("battery", App.battery).put("charging", App.charging); } catch (JSONException e) { return null; }
    }

    // ---- what the other side does ----
    @Override public void changed(int peer, Calls.State s) {
        Diary.add("net " + s);
        if (s == Calls.State.RINGING_HERE) {
            Bundle x = new Bundle(), own = new Bundle();
            own.putInt("peer", peer);
            own.putString("call", Calls.get().id());
            x.putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("tel", Store.get(app).person(peer).number, null));
            x.putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, own);
            own.putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("tel", Store.get(app).person(peer).number, null));
            try { app.getSystemService(TelecomManager.class).addNewIncomingCall(handle(), x); }
            catch (RuntimeException e) { Diary.add("net incoming refused " + e.getClass().getSimpleName()); Calls.get().end(); }
        } else if (s == Calls.State.TALKING) { if (line != null) line.setActive(); LinkService.show(app); }
    }

    @Override public void ended(int peer, Calls.End why, boolean incoming) {
        Diary.add("net ended " + why);
        NetConnection l = line;
        line = null;
        LinkService.show(app);
        if (l != null) l.over(why);
        if (!incoming && (why == Calls.End.OFFLINE || why == Calls.End.FAILED)) Trouble.tell(app, "คุณพ่อโทรหา " + Store.get(app).called(peer) + " ผ่านเน็ตไม่ติด กำลังโทรผ่านซิมแทน", 1);
        if (!incoming && (why == Calls.End.OFFLINE || why == Calls.End.NO_ANSWER || why == Calls.End.FAILED)) sim(peer);
    }

    @Override public void online(boolean on) { Diary.add(on ? "net online" : "net offline"); if (on) Trouble.send(app); }

    /** Another family phone has a problem: passed on to the one who looks after all of them. */
    @Override public void note(int peer, JSONObject j) {
        String t = j.optString("text");
        if (peer != Trouble.to(app) && !t.isEmpty()) Trouble.tell(app, "เครื่อง" + Store.get(app).called(peer) + ": " + t.substring(0, Math.min(200, t.length())), 1);
    }
}

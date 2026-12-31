package com.tas.seniorphone;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.DisconnectCause;
import android.telecom.InCallService;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import java.util.List;

public class SeniorInCallService extends InCallService {
    private static final int NOTE = 7, ALERT = 8;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Call speakerDone;

    private final Call.Callback cb = new Call.Callback() {
        @Override public void onStateChanged(Call c, int s) { Diary.add("call " + CallHub.id(c) + " state " + s); update(); }
        @Override public void onDetailsChanged(Call c, Call.Details d) { CallHub.changed(); }
    };

    private Ringer ringer;
    private Call muted;

    @Override public void onCreate() { super.onCreate(); ringer = new Ringer(this); }

    /** Someone pressed a volume key: quiet for this call. */
    @Override public void onSilenceRinger() {
        muted = CallHub.find(Call.STATE_RINGING);
        ringer.stop();
    }

    /** Full ringing only when nobody is being talked to; a second call beeps softly. */
    private void ringOrNot(Call ringing) {
        boolean talking = CallHub.find(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_HOLDING) != null;
        if (ringing == null || ringing == muted) ringer.stop(); else ringer.start(ringing, talking);
    }

    /** A number nobody knows does not ring and shows nothing; the one who looks after the phones is told who it was. */
    private boolean silenced(Call c) {
        Call.Details d = c.getDetails();
        if (c.getState() != Call.STATE_RINGING || d == null || d.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) || d.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE)
            || d.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL)) return false;
        String n = CallHub.number(c);
        if (!Store.get(this).stranger(n)) return false;
        Diary.add("unknown caller silenced");
        c.reject(false, null);
        Trouble.tell(this, n.isEmpty() ? "มีสายไม่แสดงเบอร์โทรหาคุณพ่อ เครื่องไม่ได้ดัง" : "เบอร์ไม่รู้จัก " + PhoneNum.normalize(n) + " โทรหาคุณพ่อ เครื่องไม่ได้ดัง", 1);
        return true;
    }

    @Override public void onCallAdded(Call c) {
        if (silenced(c)) { CallHub.service = this; return; }
        CallHub.service = this;
        CallHub.lastFailed = CallHub.lastBusy = false;
        Dialer.added(c);
        CallHub.calls.add(c);
        Diary.add("call " + CallHub.id(c) + " added state " + c.getState() + (Store.get(this).byNumber(CallHub.number(c)) == null ? " unknown caller" : " family"));
        c.registerCallback(cb, h);
        ReminderService.deferForCall(this);
        update();
        startActivity(new Intent(this, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override public void onCallRemoved(Call c) {
        if (!CallHub.calls.contains(c)) return; // it was silenced and never shown
        c.unregisterCallback(cb);
        CallHub.calls.remove(c);
        DisconnectCause d = c.getDetails() == null ? null : c.getDetails().getDisconnectCause();
        int code = d == null ? DisconnectCause.UNKNOWN : d.getCode();
        Diary.add("call " + CallHub.id(c) + " ended cause " + code);
        CallHub.lastBusy = code == DisconnectCause.BUSY;
        CallHub.lastFailed = CallHub.lastBusy || code == DisconnectCause.ERROR || code == DisconnectCause.RESTRICTED;
        if (code == DisconnectCause.ERROR && c.getDetails() != null && c.getDetails().getCallDirection() == Call.Details.DIRECTION_OUTGOING) {
            Store.Person p = Store.get(this).byNumber(CallHub.number(c));
            if (p != null) Trouble.tell(this, "คุณพ่อโทรหา " + Store.get(this).called(p.i) + " ผ่านซิมไม่ติด อาจไม่มีสัญญาณหรือเงินหมด", 0);
        }
        if (c == speakerDone) speakerDone = null;
        if (c == muted) muted = null;
        if (CallHub.calls.size() == 1 && CallHub.calls.get(0).getState() == Call.STATE_HOLDING) CallHub.calls.get(0).unhold();
        update();
    }

    @Override public void onCallAudioStateChanged(CallAudioState a) {
        if (CallHub.audio == null || CallHub.audio.getRoute() != a.getRoute()) Diary.add("sound route " + a.getRoute());
        CallHub.audio = a;
        autoSpeaker();
        CallHub.changed();
    }

    @Override public boolean onUnbind(Intent i) {
        ringer.stop();
        muted = null;
        h.removeCallbacksAndMessages(null);
        for (Call c : CallHub.calls) c.unregisterCallback(cb);
        CallHub.calls.clear();
        CallHub.service = null;
        CallHub.audio = null;
        getSystemService(NotificationManager.class).cancel(NOTE);
        getSystemService(NotificationManager.class).cancel(ALERT);
        CallHub.changed();
        return super.onUnbind(i);
    }

    private void update() {
        Call ringing = CallHub.find(Call.STATE_RINGING);
        ringOrNot(ringing);
        Call pick = CallHub.find(Call.STATE_SELECT_PHONE_ACCOUNT);
        if (pick != null) chooseSim(pick);
        autoSpeaker();
        notifyCall(ringing);
        CallHub.changed();
    }

    /** Two SIMs and no default: use the first one so the elder never sees a SIM chooser. */
    private void chooseSim(Call c) {
        try {
            List<PhoneAccountHandle> l = getSystemService(TelecomManager.class).getCallCapablePhoneAccounts();
            if (!l.isEmpty()) { c.phoneAccountSelected(l.get(0), false); return; }
        } catch (SecurityException e) { /* fall through */ }
        c.disconnect();
    }

    /** Once per call, and never when a headset or Bluetooth is in use. */
    private void autoSpeaker() {
        Call c = CallHub.find(Call.STATE_ACTIVE, Call.STATE_DIALING);
        if (c == null || c == speakerDone || CallHub.audio == null) return;
        int r = CallHub.audio.getRoute();
        if (r == CallAudioState.ROUTE_EARPIECE && Store.get(this).autoSpeaker()) setAudioRoute(CallAudioState.ROUTE_SPEAKER);
        speakerDone = c;
    }

    private Call alerted; // the ringing call whose pop-up is showing now
    private final Runnable alert = new Runnable() {
        @Override public void run() {
            Call r = CallHub.find(Call.STATE_RINGING);
            if (r == null) return;
            if (InCallActivity.ready(SeniorInCallService.this)) quietAlert();
            else if (alerted != r) { alerted = r; post(r, r, true); }
            h.postDelayed(this, 1000); // the page can be left while it still rings
        }
    };

    private void quietAlert() {
        alerted = null;
        getSystemService(NotificationManager.class).cancel(ALERT);
    }

    /** Quiet entry at once. The pop-up only comes while the call page is not in front, so it never covers the caller's face. */
    private void notifyCall(Call ringing) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        h.removeCallbacks(alert);
        if (ringing == null) quietAlert(); else h.postDelayed(alert, 1500);
        Call c = CallHub.top();
        if (c == null) nm.cancel(NOTE); else post(c, ringing, false);
    }

    private void post(Call c, Call ringing, boolean loud) {
        Store.Person p = Store.get(this).byNumber(CallHub.number(c));
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, loud ? "incoming" : "ongoing")
            .setSmallIcon(R.drawable.ic_phone).setContentTitle(p != null ? p.name : Store.get(this).friendly(CallHub.number(c)) != null ? Store.get(this).friendly(CallHub.number(c)) : "ไม่รู้จัก")
            .setContentText(ringing != null ? "โทรเข้ามา" : "กำลังโทร").setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_CALL);
        if (ringing != null) {
            if (loud) b.setFullScreenIntent(open, true);
            b.addAction(new Notification.Action.Builder(null, "ไม่รับ", action("reject", 2, ringing)).build());
            b.addAction(new Notification.Action.Builder(null, "รับสาย", action("answer", 3, ringing)).build());
        } else b.addAction(new Notification.Action.Builder(null, "วางสาย", action("end", 4, c)).build());
        getSystemService(NotificationManager.class).notify(loud ? ALERT : NOTE, b.build());
    }

    private PendingIntent action(String a, int code, Call c) {
        return PendingIntent.getBroadcast(this, code, new Intent(this, CallActionReceiver.class).setAction(a).putExtra("id", CallHub.id(c))
            .setData(android.net.Uri.fromParts("call", a + CallHub.id(c), null)),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}

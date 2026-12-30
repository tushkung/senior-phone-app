package com.tas.seniorphone;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
        @Override public void onStateChanged(Call c, int s) { update(); }
        @Override public void onDetailsChanged(Call c, Call.Details d) { CallHub.changed(); }
    };

    // Ringtone and name take turns, so the name can be heard. The system rings first; this service takes over only
    // when it holds a ringtone of its own and a voice, so a failure leaves the normal ringing alone.
    private Ringtone ring;
    private long tookOver;

    private final Runnable announce = new Runnable() {
        @Override public void run() {
            Call c = CallHub.find(Call.STATE_RINGING);
            if (c == null || CallHub.find(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_HOLDING) != null || !Store.get(SeniorInCallService.this).speakCaller()) return;
            if (!Voice.ready()) { if (ring != null) playRing(); return; } // the voice failed on the way: just keep ringing
            if (ring == null && !takeOver()) return;
            ring.stop();
            Store.Person p = Store.get(SeniorInCallService.this).byNumber(CallHub.number(c));
            String said = p == null ? "มีสายโทรเข้า" : p.name + " โทรมา";
            Voice.say(said, AudioAttributes.USAGE_NOTIFICATION_RINGTONE);
            App.trace("say");
            h.postDelayed(again, 1800 + 90L * said.length());
        }
    };
    private final Runnable again = new Runnable() {
        @Override public void run() {
            if (ring == null || CallHub.find(Call.STATE_RINGING) == null) return;
            playRing();
            h.postDelayed(announce, 4000);
        }
    };

    private void playRing() {
        ring.play();
        Ui.buzz(this, 700);
        App.trace("ring");
    }

    private boolean takeOver() {
        if (getSystemService(AudioManager.class).getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return false;
        try {
            Ringtone r = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            if (r == null) return false;
            r.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            r.setLooping(true);
            tookOver = SystemClock.elapsedRealtime();
            getSystemService(TelecomManager.class).silenceRinger();
            ring = r;
            return true;
        } catch (RuntimeException e) { return false; }
    }

    private void stopRing() {
        h.removeCallbacks(announce);
        h.removeCallbacks(again);
        if (ring != null) { ring.stop(); ring = null; App.trace("stop"); }
    }

    /** A volume key: quiet for this call. Our own take-over also arrives here and is ignored. */
    @Override public void onSilenceRinger() {
        if (SystemClock.elapsedRealtime() - tookOver < 1500) return;
        stopRing();
        Voice.stop();
    }

    @Override public void onCallAdded(Call c) {
        CallHub.service = this;
        CallHub.lastFailed = CallHub.lastBusy = false;
        Dialer.added(c);
        CallHub.calls.add(c);
        c.registerCallback(cb, h);
        ReminderService.deferForCall(this);
        update();
        startActivity(new Intent(this, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if (c.getState() == Call.STATE_RINGING) {
            h.removeCallbacks(announce);
            h.postDelayed(announce, 3000);
        }
    }

    @Override public void onCallRemoved(Call c) {
        c.unregisterCallback(cb);
        CallHub.calls.remove(c);
        DisconnectCause d = c.getDetails() == null ? null : c.getDetails().getDisconnectCause();
        int code = d == null ? DisconnectCause.UNKNOWN : d.getCode();
        CallHub.lastBusy = code == DisconnectCause.BUSY;
        CallHub.lastFailed = CallHub.lastBusy || code == DisconnectCause.ERROR || code == DisconnectCause.RESTRICTED;
        if (c == speakerDone) speakerDone = null;
        if (CallHub.calls.size() == 1 && CallHub.calls.get(0).getState() == Call.STATE_HOLDING) CallHub.calls.get(0).unhold();
        update();
    }

    @Override public void onCallAudioStateChanged(CallAudioState a) {
        CallHub.audio = a;
        autoSpeaker();
        CallHub.changed();
    }

    @Override public boolean onUnbind(Intent i) {
        stopRing();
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
        if (ringing == null) {
            stopRing();
            Voice.stop();
        }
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
            .setSmallIcon(R.drawable.ic_phone).setContentTitle(p == null ? "ไม่รู้จัก" : p.name)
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

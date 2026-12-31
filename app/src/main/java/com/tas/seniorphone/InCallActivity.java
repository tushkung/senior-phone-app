package com.tas.seniorphone;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

public class InCallActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable close = () -> { finish(); startActivity(new Intent(this, HomeActivity.class)); };
    private final Runnable listener = this::render;
    private static boolean front;
    /** Really in front of the elder: resumed and the screen is on. */
    static boolean ready(android.content.Context c) { return front && c.getSystemService(PowerManager.class).isInteractive(); }
    @Override protected void onResume() { super.onResume(); front = true; }
    @Override protected void onPause() { super.onPause(); front = false; }
    private String shownKey = "";
    private String lastNumber = "";
    private long shown;
    private Ui u;
    private FrameLayout speakerSlot;
    private PowerManager.WakeLock ear;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (android.os.Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> {});
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            ear = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "senior:ear");
            ear.setReferenceCounted(false);
        }
    }

    @SuppressLint("MissingSuperCall")
    @Override public void onBackPressed() {}

    @Override protected void onStart() {
        super.onStart();
        shownKey = "";
        CallHub.ui = listener;
        render();
    }

    @Override protected void onStop() {
        super.onStop();
        if (CallHub.ui == listener) CallHub.ui = null;
        h.removeCallbacks(close);
        if (ear != null && ear.isHeld()) ear.release();
        if (!CallHub.busy()) finish();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        if (ear != null && ear.isHeld()) ear.release();
    }

    private boolean early() { return SystemClock.elapsedRealtime() - shown < 500; }

    private void render() {
        u = new Ui(this);
        Call c = CallHub.top();
        if (c != null) { h.removeCallbacks(close); lastNumber = CallHub.number(c); }
        int st = c == null ? Call.STATE_DISCONNECTED : c.getState();
        String kind = c == null ? "end" : st == Call.STATE_RINGING ? "ring" : st == Call.STATE_ACTIVE ? "talk" : st == Call.STATE_HOLDING ? "hold" : "dial";
        String key = kind + (c == null ? 0 : CallHub.id(c)) + lastNumber;
        earSensor(kind.equals("talk") || kind.equals("dial"));
        if (key.equals(shownKey)) { speaker(); return; }
        boolean sameButtons = shownKey.startsWith("dial") && kind.equals("talk");
        shownKey = key;
        if (!sameButtons) shown = SystemClock.elapsedRealtime();

        Store.Person p = Store.get(this).byNumber(lastNumber);
        String who = p != null ? p.name : Store.get(this).friendly(lastNumber) != null ? Store.get(this).friendly(lastNumber) : PhoneNum.same(lastNumber, Dialer.EMERGENCY) ? "1669" : lastNumber.isEmpty() ? "ไม่รู้จัก" : "ไม่รู้จัก\n" + lastNumber;
        LinearLayout root = u.col();
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(u.dp(26), u.dp(18), u.dp(26), u.dp(18));
        boolean sos = PhoneNum.same(lastNumber, Dialer.EMERGENCY);
        root.addView(u.face(p != null ? p.i : sos ? -3 : -2), new LinearLayout.LayoutParams(u.dp(300), 0, 1));
        String line = kind.equals("ring") ? "โทรมา" : kind.equals("talk") ? "กำลังคุย" : kind.equals("hold") ? "พักสายอยู่" : kind.equals("dial") ? "กำลังโทร" : CallHub.lastBusy ? "สายไม่ว่าง" : CallHub.lastFailed ? "โทรไม่สำเร็จ" : "วางสายแล้ว";
        // Seen: only the name or number, small, for whoever stands next to the elder. Two lines high, so the buttons never move.
        android.widget.TextView name = u.text(p != null ? p.name : sos ? "1669" : lastNumber, 26, u.ink);
        name.setMaxLines(1);
        name.setContentDescription(who + " " + line);
        root.addView(name, u.lp(-1, u.dp(44), 0, 8));
        speakerSlot = null;
        if (kind.equals("ring")) {
            LinearLayout yes = u.picture("รับสาย", u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, R.drawable.ic_phone, 92);
            yes.setOnClickListener(v -> { if (!early()) CallHub.answer(c); });
            root.addView(yes, u.lp(-1, u.dp(146), 0, 12));
            LinearLayout no = u.hangUp("ไม่รับ");
            no.setOnClickListener(v -> { if (!early()) CallHub.reject(c); });
            root.addView(no, u.lp(-1, u.dp(100), 0, 24));
        } else if (c != null) {
            if (kind.equals("hold")) {
                LinearLayout on = u.picture("กลับไปคุย", u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, R.drawable.ic_phone, 64);
                on.setOnClickListener(v -> { if (!early()) CallHub.resume(c); });
                root.addView(on, u.lp(-1, u.dp(100), 0, 18));
            }
            speakerSlot = new FrameLayout(this);
            root.addView(speakerSlot, u.lp(-1, u.dp(110), 0, 12));
            LinearLayout end = u.hangUp("วางสาย");
            end.setOnClickListener(v -> { if (!early()) CallHub.end(c); });
            root.addView(end, u.lp(-1, u.dp(136), 0, 24));
            speaker();
        } else {
            if (CallHub.lastFailed) Voice.hint(CallHub.lastBusy ? "สายไม่ว่าง" : "โทรไม่สำเร็จ");
            h.removeCallbacks(close);
            h.postDelayed(close, CallHub.lastFailed ? 3500 : 1200);
        }
        Ui.setRoot(this, root, u.bg);
    }

    private void speaker() {
        if (speakerSlot == null) return;
        boolean on = CallHub.speakerOn();
        speakerSlot.removeAllViews();
        LinearLayout b = u.picture(on ? "ลำโพง เปิดอยู่" : "ลำโพง ปิดอยู่", on ? (u.light ? u.ink : Ui.PALE) : u.card, on ? u.bg : u.ink, on ? R.drawable.ic_speaker : R.drawable.ic_speaker_off, 72);
        b.setOnClickListener(v -> { if (early()) return; Ui.buzz(this, 60); CallHub.toggleSpeaker(); });
        speakerSlot.addView(b, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Screen goes dark against the ear, only while the earpiece is in use. */
    @SuppressLint("WakelockTimeout")
    private void earSensor(boolean inCall) {
        if (ear == null) return;
        boolean want = inCall && CallHub.audio != null && CallHub.audio.getRoute() == CallAudioState.ROUTE_EARPIECE;
        if (want && !ear.isHeld()) ear.acquire();
        else if (!want && ear.isHeld()) ear.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY);
    }
}

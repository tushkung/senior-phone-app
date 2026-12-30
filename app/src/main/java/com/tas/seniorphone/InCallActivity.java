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
        String who = p != null ? p.name : PhoneNum.same(lastNumber, Dialer.EMERGENCY) ? "1669" : lastNumber.isEmpty() ? "ไม่รู้จัก" : "ไม่รู้จัก\n" + lastNumber;
        LinearLayout root = u.col();
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(u.dp(26), u.dp(18), u.dp(26), u.dp(18));
        root.addView(u.face(p == null ? -1 : p.i), new LinearLayout.LayoutParams(u.dp(230), 0, 1));
        String line = kind.equals("ring") ? "โทรมา" : kind.equals("talk") ? "กำลังคุย" : kind.equals("hold") ? "พักสายอยู่" : kind.equals("dial") ? "กำลังโทร" : CallHub.lastBusy ? "สายไม่ว่าง" : CallHub.lastFailed ? "โทรไม่สำเร็จ" : "วางสายแล้ว";
        root.addView(u.text(who, 36, u.ink), u.lp(-1, -2, 0, 10));
        root.addView(u.text(line, 24, u.ink), u.lp(-1, -2, 0, 2));
        speakerSlot = null;
        if (kind.equals("ring")) {
            LinearLayout yes = u.button(R.drawable.ic_phone, "รับสาย", null, u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, 38);
            yes.setOnClickListener(v -> { if (!early()) CallHub.answer(c); });
            root.addView(yes, u.lp(-1, u.dp(124), 0, 18));
            LinearLayout no = u.button(0, "ไม่รับ", null, u.card, u.ink, 28);
            no.setOnClickListener(v -> { if (!early()) CallHub.reject(c); });
            root.addView(no, u.lp(u.dp(210), u.dp(80), 0, 28));
        } else if (c != null) {
            if (kind.equals("hold")) {
                LinearLayout on = u.button(R.drawable.ic_phone, "กลับไปคุย", null, u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, 32);
                on.setOnClickListener(v -> { if (!early()) CallHub.resume(c); });
                root.addView(on, u.lp(-1, u.dp(100), 0, 18));
            }
            speakerSlot = new FrameLayout(this);
            root.addView(speakerSlot, u.lp(-1, u.dp(104), 0, 18));
            LinearLayout end = u.button(0, "วางสาย", null, u.light ? Ui.RED : u.card, u.light ? 0xFFFFFFFF : u.ink, 34);
            end.setOnClickListener(v -> { if (!early()) CallHub.end(c); });
            root.addView(end, u.lp(-1, u.dp(108), 0, 28));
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
        LinearLayout b = u.button(R.drawable.ic_speaker, "ลำโพง", on ? "เปิดอยู่" : "ปิดอยู่", on ? (u.light ? u.ink : Ui.PALE) : u.card, on ? u.bg : u.ink, 32);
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

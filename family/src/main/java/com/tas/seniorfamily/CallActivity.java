package com.tas.seniorfamily;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.tas.seniornet.Calls;

/** He calls, or we are talking. */
public class CallActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Kit k = new Kit(this);
    private final Runnable tick = this::tick;
    private TextView line;
    private static long since; // when the talk began
    private static boolean muted;
    private boolean speaker, answerWaits;
    private String wanted; // the call that was accepted on the notification
    private String asking = "";
    private Calls.State shown;
    private PowerManager.WakeLock ear;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) { ear = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "family:ear"); ear.setReferenceCounted(false); }
        wish(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); wish(i); }
    private void wish(Intent i) { if ("answer".equals(i.getAction())) { i.setAction(null); wanted = i.getStringExtra("call"); } }

    @Override protected void onStart() { super.onStart(); App.me.ui = this::draw; shown = null; draw(); }
    @Override protected void onResume() {
        super.onResume();
        if (wanted != null && Calls.get() != null && Calls.get().id().equals(wanted)) answer(); // only now may the microphone start
        wanted = null;
        if (state() != Calls.State.IDLE) LinkService.show(this); // now the microphone may stay on with the screen off
    }
    @Override protected void onStop() { super.onStop(); App.me.ui = null; h.removeCallbacksAndMessages(null); near(false); if (state() == Calls.State.IDLE) finish(); }
    @SuppressLint("MissingSuperCall") @Override public void onBackPressed() { if (state() != Calls.State.RINGING_HERE) super.onBackPressed(); }

    private Calls.State state() { return Calls.get() == null ? Calls.State.IDLE : Calls.get().state(); }

    private void answer() {
        if (Calls.get() == null) return;
        if (App.me.mic()) { if (Calls.get() != null) Calls.get().answer(); return; }
        answerWaits = true;
        asking = Calls.get().id();
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        super.onRequestPermissionsResult(c, p, r);
        if (answerWaits && App.me.mic()) { if (Calls.get().id().equals(asking)) answer(); }
        else if (answerWaits) android.widget.Toast.makeText(this, "ต้องอนุญาตไมโครโฟนก่อน จึงจะคุยได้", android.widget.Toast.LENGTH_LONG).show();
        answerWaits = false;
    }

    private void draw() {
        Calls.State s = state();
        if (s == shown) return;
        if (s == Calls.State.TALKING) since = SystemClock.elapsedRealtime();
        if (shown == null && s != Calls.State.TALKING) { muted = false; }
        shown = s;
        near(s != Calls.State.IDLE && s != Calls.State.RINGING_HERE && !speaker);
        LinearLayout r = k.col(Kit.NIGHT);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setPadding(k.dp(24), k.dp(40), k.dp(24), k.dp(28));
        boolean ring = s == Calls.State.RINGING_HERE;
        TextView who = k.text(App.me.dad() + (ring ? "โทรมา" : ""), 32, Kit.WHITE, true);
        line = k.text("", 19, 0xFFD5DDE4, false);
        line.setGravity(Gravity.CENTER);
        r.addView(who);
        r.addView(line, k.wide(6));
        r.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        r.addView(k.face(230));
        r.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout row = new LinearLayout(this);
        if (ring) {
            row.addView(round("ไม่รับ", R.drawable.ic_phone, Kit.RED, 88, 135, () -> Calls.get().end()), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(round("รับสาย", R.drawable.ic_phone, 0xFF1C7A43, 88, 0, this::answer), new LinearLayout.LayoutParams(0, -2, 1));
        } else if (s != Calls.State.IDLE) {
            row.addView(round(muted ? "เปิดไมค์" : "ปิดไมค์", R.drawable.ic_mic_off, muted ? 0xFF92400E : 0xFF33434F, 76, 0, () -> { muted = !muted; Calls.get().mute(muted); again(); }), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(round("วางสาย", R.drawable.ic_phone, Kit.RED, 76, 135, () -> Calls.get().end()), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(round(speaker ? "ปิดลำโพง" : "ลำโพง", R.drawable.ic_speaker, speaker ? 0xFF1C7A43 : 0xFF33434F, 76, 0, () -> { speaker = !speaker; getSystemService(AudioManager.class).setSpeakerphoneOn(speaker); again(); }), new LinearLayout.LayoutParams(0, -2, 1));
        }
        r.addView(row, k.wide(0));
        if (s != Calls.State.IDLE && !ring) r.addView(k.button("กดค้าง เพื่อโทรผ่านซิม", R.drawable.ic_press, 0, Kit.WHITE, Kit.WHITE, 17, true, () -> { Calls.get().end(); k.sim(); finish(); }), k.wide(18));
        if (s == Calls.State.IDLE && App.me.simNext) r.addView(k.button("กดค้าง เพื่อโทรผ่านซิม", R.drawable.ic_press, Kit.WHITE, Kit.INK, 0, 20, true, () -> { k.sim(); finish(); }), k.wide(18));
        k.show(r, Kit.NIGHT);
        tick();
        h.removeCallbacksAndMessages(null);
        if (s == Calls.State.IDLE) { if (App.me.last.isEmpty()) finish(); else h.postDelayed(this::finish, App.me.simNext ? 12_000 : 1500); }
        else h.postDelayed(tick, 1000);
    }

    /** Draws the same state again after a button changed its look; the clock goes on. */
    private void again() { long t = since; shown = null; boolean m = muted; draw(); since = t; muted = m; }

    private void tick() {
        Calls.State s = state();
        long t = (SystemClock.elapsedRealtime() - since) / 1000;
        line.setText(s == Calls.State.RINGING_HERE ? "โทรผ่านเน็ต" : s == Calls.State.CALLING ? "กำลังเรียก" : s == Calls.State.RINGING_THERE ? "เครื่องปลายทางกำลังดัง"
            : s == Calls.State.CONNECTING ? "กำลังเชื่อมต่อ" : s == Calls.State.TALKING ? String.format(java.util.Locale.US, "คุยผ่านเน็ต %02d:%02d", t / 60, t % 60) : App.me.last);
        if (s != Calls.State.IDLE) { h.removeCallbacks(tick); h.postDelayed(tick, 1000); }
    }

    private View round(String s, int icon, int fill, int size, int turn, Runnable r) {
        LinearLayout l = k.col(0);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView v = k.icon(icon, Kit.WHITE);
        v.setRotation(turn);
        android.widget.FrameLayout b = new android.widget.FrameLayout(this);
        b.setBackground(k.plate(fill, 0, size / 2f));
        b.addView(v, new android.widget.FrameLayout.LayoutParams(k.dp(size * .48f), k.dp(size * .48f), Gravity.CENTER));
        b.setContentDescription(s);
        k.press(b, false, r);
        l.addView(b, new LinearLayout.LayoutParams(k.dp(size), k.dp(size)));
        TextView t = k.text(s, 16, Kit.WHITE, false);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        t.setPadding(0, k.dp(8), 0, 0);
        l.addView(t);
        return l;
    }

    /** The screen goes dark at the ear. */
    @SuppressLint("WakelockTimeout")
    private void near(boolean on) {
        if (ear == null) return;
        if (on && !ear.isHeld()) ear.acquire(); else if (!on && ear.isHeld()) ear.release();
    }
}

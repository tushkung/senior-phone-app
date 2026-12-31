package com.tas.seniorphone;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class HomeActivity extends Activity {
    private Ui u;
    private TextView clock;
    private BatteryBar power;
    private LinearLayout torch;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable care = () -> startActivity(new Intent(this, CareActivity.class));
    private boolean more, left, swallow; // more: the page with the other people
    private long turned;
    private boolean dimmed, dimSoon;
    private final Runnable dimmer = () -> { dimSoon = false; dim(true); };
    private final Runnable firstPage = () -> turn(false);
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { bar(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> { if (more) turn(false); });
    }

    @SuppressLint("MissingSuperCall") // Home is the last screen: Back only leaves the second page.
    @Override public void onBackPressed() { if (more) turn(false); }

    private void turn(boolean to) {
        more = to;
        turned = SystemClock.elapsedRealtime();
        build();
        waitAgain();
    }

    /** Untouched for a minute: back to the first page. */
    private void waitAgain() {
        h.removeCallbacks(firstPage);
        if (more) h.postDelayed(firstPage, 60_000);
    }

    @Override public void onUserInteraction() { super.onUserInteraction(); brighten(); }

    /** On the charger this page stays lit, so the buttons are always there; at night it goes dark but readable. */
    private void lamp() {
        boolean stay = App.charging && Store.get(this).stayOn();
        if (stay) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!stay || !App.night(this)) {
            h.removeCallbacks(dimmer);
            dimSoon = false;
            dim(false);
        } else if (!dimmed && !dimSoon) {
            dimSoon = true;
            h.postDelayed(dimmer, 30_000);
        }
    }

    /** The page was touched: light, and all waiting starts over. */
    private void brighten() {
        waitAgain();
        h.removeCallbacks(dimmer);
        dimSoon = false;
        dim(false);
        lamp();
    }

    private void dim(boolean on) {
        if (dimmed == on) return;
        dimmed = on;
        WindowManager.LayoutParams a = getWindow().getAttributes();
        a.screenBrightness = on ? 0.02f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(a);
    }

    /** A second tap right after the page turned must not call whoever is now under the finger, and the first tap on a dimmed page only lights it. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            swallow = dimmed || SystemClock.elapsedRealtime() - turned < 700;
            if (dimmed) brighten();
        }
        return swallow || super.dispatchTouchEvent(e);
    }

    @Override protected void onResume() {
        super.onResume();
        if (left) turned = SystemClock.elapsedRealtime(); // the page changed while away
        left = false;
        Store.get(this).changed = this::build;
        build();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        registerReceiver(tick, f);
        Torch.listen(this, this::torchLabel);
    }

    @Override protected void onPause() {
        super.onPause();
        Store.get(this).changed = null;
        unregisterReceiver(tick);
        Torch.listen(this, null);
        h.removeCallbacks(care);
        h.removeCallbacks(firstPage);
        h.removeCallbacks(dimmer);
        dimSoon = false;
        dim(false);
        left = more;
        more = false; // always come back to the first page
    }

    private void build() {
        u = new Ui(this);
        Store s = Store.get(this);
        LinearLayout root = u.col();
        root.setPadding(0, 0, 0, u.dp(10));

        LinearLayout bar = new CareBar(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(u.dp(20), 0, u.dp(20), 0);
        clock = u.text("", 26, u.ink);
        power = new BatteryBar(u);
        bar.addView(clock, new LinearLayout.LayoutParams(0, -2, 1));
        clock.setGravity(Gravity.START);
        bar.addView(power, new LinearLayout.LayoutParams(u.dp(150), u.dp(32)));
        root.addView(bar, new LinearLayout.LayoutParams(-1, u.dp(56)));

        LinearLayout body = u.col();
        int side = Math.round(getResources().getDisplayMetrics().widthPixels * (u.light ? 0.05f : 0.08f));
        body.setPadding(side, 0, side, 0);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        java.util.List<Store.Person> on = new java.util.ArrayList<>();
        boolean others = false, any = false;
        for (int i = 0; i < Store.PEOPLE; i++) {
            Store.Person p = s.person(i);
            if (!p.on) continue;
            any = true;
            if (p.more) others = true;
            if (p.more == more) on.add(p);
        }
        LinearLayout people = u.col(); // the same height on both pages, so 1669 never moves
        body.addView(people, new LinearLayout.LayoutParams(-1, 0, 400));
        if (!any) {
            TextView t = u.text("ให้ผู้ดูแลตั้งค่าก่อน\nครั้งต่อไปใช้สองนิ้วกดค้างที่นาฬิกาด้านบน 3 วินาที", 22, u.ink);
            people.addView(t, new LinearLayout.LayoutParams(-1, 0, 3));
            LinearLayout set = u.worded("เริ่มตั้งค่า", u.card, u.ink, 28);
            set.setOnClickListener(v -> startActivity(new Intent(this, CareActivity.class)));
            people.addView(set, u.lp(-1, 0, 1, 10));
        } else if (!u.light) {
            for (Store.Person p : on) people.addView(person(p, on.size() == 1), u.lp(-1, 0, 148, 10));
        } else {
            for (int i = 0; i < on.size(); i += 2) {
                LinearLayout r = u.row();
                r.addView(person(on.get(i), true), new LinearLayout.LayoutParams(0, -1, 1));
                if (i + 1 < on.size()) {
                    LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -1, 1);
                    q.leftMargin = u.dp(10);
                    r.addView(person(on.get(i + 1), true), q);
                }
                people.addView(r, u.lp(-1, 0, 296, 10));
            }
        }
        if (others && !more) {
            LinearLayout go = u.step("ดูคนอื่น", false);
            go.setOnClickListener(v -> { Ui.buzz(this, 40); turn(true); Voice.hint("เลือกคนที่จะโทรหา"); });
            people.addView(go, on.isEmpty() ? u.lp(-1, -1, 0, 10) : u.lp(-1, 0, 92, 10));
        }
        LinearLayout sos = u.ambulance("1669", s.real1669(), 92, 34, false, () -> startActivity(new Intent(this, EmergencyActivity.class)));
        body.addView(sos, u.lp(-1, 0, 116, 10));

        torch = null;
        if (CallHub.busy() && !more) { // 1669 stays reachable during a call; this leads back to it
            LinearLayout back = u.picture("กลับไปคุยสาย", u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, R.drawable.ic_phone, 54);
            back.setOnClickListener(v -> startActivity(new Intent(this, InCallActivity.class)));
            body.addView(back, u.lp(-1, u.dp(76), 0, 14));
            bar();
            Ui.setRoot(this, root, u.bg);
            return;
        }
        if (more) {
            LinearLayout back = u.step("กลับ", true);
            back.setOnClickListener(v -> turn(false));
            body.addView(back, u.lp(-1, u.dp(76), 0, 14));
            bar();
            Ui.setRoot(this, root, u.bg);
            return;
        }
        // Press and hold: it sits where the hand grips the phone and was switched on by accident.
        torch = new PersonButton(this, s.holdMs(), () -> { boolean was = Torch.on(); Voice.hint(!Torch.toggle(this) ? "เปิดไฟฉายไม่ได้" : was ? "ปิดไฟฉายแล้ว" : "เปิดไฟฉายแล้ว"); },
            () -> Voice.hint(Torch.on() ? "กดค้างไว้ เพื่อปิดไฟฉาย" : "กดค้างไว้ เพื่อเปิดไฟฉาย"));
        torch.setClipToOutline(true);
        torch.setGravity(Gravity.CENTER);
        body.addView(torch, u.lp(-1, u.dp(76), 0, 14));
        torchLabel();
        bar();
        Ui.setRoot(this, root, u.bg);
    }

    /** The photo is what counts. The small name is for the family. */
    private View person(Store.Person p, boolean tile) {
        PersonButton b = new PersonButton(this, p.hold ? Store.get(this).holdMs() : 0, () -> call(p),
            () -> Voice.hint("กดค้างไว้ เพื่อโทรหา " + p.name));
        b.setBackground(u.box(u.card));
        b.setClipToOutline(true);
        b.setContentDescription("โทรหา " + p.name + (p.hold ? " กดค้าง" : ""));
        int wide = getResources().getDisplayMetrics().widthPixels, pad = u.dp(9);
        TextView n = u.name(p.name, 22, u.ink, tile ? wide * 9 / 20 - u.dp(76) : wide * 84 / 100 - u.dp(210));
        View face = u.face(p.i), press = u.icon(R.drawable.ic_press, u.ink);
        b.setPadding(pad, pad, pad, pad);
        LinearLayout names = u.row();
        if (tile) {
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.addView(face, new LinearLayout.LayoutParams(-1, 0, 1));
            names.addView(n);
            if (p.hold) {
                LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(u.dp(32), u.dp(32));
                q.leftMargin = u.dp(8);
                names.addView(press, q);
            }
            names.setGravity(Gravity.CENTER);
            b.addView(names, new LinearLayout.LayoutParams(-1, -2));
        } else {
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.addView(face, new LinearLayout.LayoutParams(u.dp(126), -1));
            n.setGravity(Gravity.START);
            n.setPadding(u.dp(14), 0, 0, 0);
            b.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            if (p.hold) b.addView(press, new LinearLayout.LayoutParams(u.dp(46), u.dp(46)));
        }
        return b;
    }

    private void call(Store.Person p) {
        if (!p.callable()) { Voice.hint("ยังไม่ได้ตั้งเบอร์ของ " + p.name); toast("ยังไม่ได้ตั้งเบอร์"); return; }
        Ui.buzz(this, 80);
        if (NetLink.call(this, p)) return;
        String why = Dialer.blocked(this);
        if (why != null) { Voice.hint(why); toast(why); Trouble.tell(this, "คุณพ่อกดโทรหา " + Store.get(this).called(p.i) + " แต่โทรไม่ได้: " + why, 0); return; }
        if (!Dialer.call(this, p.number)) { Voice.hint("โทรไม่ได้ ให้ผู้ดูแลตรวจเครื่อง"); toast("โทรไม่ได้ ให้ผู้ดูแลตรวจสิทธิ์"); Trouble.tell(this, "คุณพ่อกดโทรหา " + Store.get(this).called(p.i) + " แต่โทรไม่ได้ ต้องตรวจสิทธิ์ของแอป", 0); }
    }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show(); }

    private void bar() {
        if (clock == null) return;
        clock.setText(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
        power.set(App.battery, App.charging);
        lamp();
    }

    private void torchLabel() {
        if (torch == null) return;
        boolean on = Torch.on();
        int fill = on ? (u.light ? u.ink : Ui.PALE) : u.bg, col = on ? u.bg : u.ink;
        torch.setBackground(u.box(fill));
        torch.removeAllViews();
        ImageView lamp = u.icon(R.drawable.ic_torch, col);
        lamp.setRotation(90);
        torch.addView(lamp, new LinearLayout.LayoutParams(u.dp(52), u.dp(52)));
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(u.dp(42), u.dp(42));
        q.leftMargin = u.dp(30);
        torch.addView(u.icon(R.drawable.ic_press, col), q);
        torch.setContentDescription(on ? "ไฟฉาย เปิดอยู่ กดค้าง" : "ไฟฉาย ปิดอยู่ กดค้าง");
    }

    /** Two fingers held on the clock bar for 3 seconds opens the caregiver page (PIN protected). */
    private class CareBar extends LinearLayout {
        CareBar(Context c) { super(c); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() == 2) h.postDelayed(care, 3000);
            else if (a == MotionEvent.ACTION_POINTER_UP || a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) h.removeCallbacks(care);
            return true;
        }
    }
}

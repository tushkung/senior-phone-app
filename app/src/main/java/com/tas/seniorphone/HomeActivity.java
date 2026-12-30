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
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class HomeActivity extends Activity {
    private Ui u;
    private TextView clock, power;
    private LinearLayout torch;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable care = () -> startActivity(new Intent(this, CareActivity.class));
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { bar(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> {});
    }

    @SuppressLint("MissingSuperCall") // Home is the last screen: Back does nothing.
    @Override public void onBackPressed() {}

    @Override protected void onResume() {
        super.onResume();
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
        power = u.text("", 20, u.ink);
        bar.addView(clock, new LinearLayout.LayoutParams(0, -2, 1));
        clock.setGravity(Gravity.START);
        bar.addView(power);
        root.addView(bar, new LinearLayout.LayoutParams(-1, u.dp(56)));

        LinearLayout body = u.col();
        int side = Math.round(getResources().getDisplayMetrics().widthPixels * (u.light ? 0.05f : 0.08f));
        body.setPadding(side, 0, side, 0);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        java.util.List<Store.Person> on = new java.util.ArrayList<>();
        for (int i = 0; i < Store.PEOPLE; i++) if (s.person(i).on) on.add(s.person(i));
        if (on.isEmpty()) {
            TextView t = u.text("ให้ผู้ดูแลตั้งค่าก่อน\nครั้งต่อไปใช้สองนิ้วกดค้างที่นาฬิกาด้านบน 3 วินาที", 22, u.ink);
            body.addView(t, new LinearLayout.LayoutParams(-1, 0, 3));
            LinearLayout set = u.button(0, "เริ่มตั้งค่า", null, u.card, u.ink, 28);
            set.setOnClickListener(v -> startActivity(new Intent(this, CareActivity.class)));
            body.addView(set, u.lp(-1, 0, 1, 10));
        } else if (!u.light) {
            for (Store.Person p : on) body.addView(person(p, false), u.lp(-1, 0, 1, 10));
        } else {
            for (int i = 0; i < on.size(); i += 2) {
                LinearLayout r = u.row();
                r.addView(person(on.get(i), true), new LinearLayout.LayoutParams(0, -1, 1));
                if (i + 1 < on.size()) {
                    LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -1, 1);
                    q.leftMargin = u.dp(10);
                    r.addView(person(on.get(i + 1), true), q);
                }
                body.addView(r, u.lp(-1, 0, 2, 10));
            }
        }
        LinearLayout sos = u.button(R.drawable.ic_ambulance, "1669", s.real1669() ? null : "โหมดทดสอบ", u.hot, u.hotInk, 36);
        sos.setOnClickListener(v -> startActivity(new Intent(this, EmergencyActivity.class)));
        body.addView(sos, u.lp(-1, 0, 1, 10));

        torch = null;
        if (CallHub.busy()) { // 1669 stays reachable during a call; this leads back to it
            LinearLayout back = u.button(R.drawable.ic_phone, "กลับไปคุยสาย", null, u.light ? Ui.GREEN : Ui.PALE, u.light ? 0xFFFFFFFF : Ui.GREEN, 26);
            back.setOnClickListener(v -> startActivity(new Intent(this, InCallActivity.class)));
            body.addView(back, u.lp(-1, u.dp(76), 0, 14));
            bar();
            Ui.setRoot(this, root, u.bg);
            return;
        }
        torch = u.row();
        torch.setClickable(true);
        torch.setFocusable(true);
        torch.setGravity(Gravity.CENTER);
        torch.setOnClickListener(v -> { Ui.buzz(this, 60); if (!Torch.toggle(this)) Voice.hint("เปิดไฟฉายไม่ได้"); });
        body.addView(torch, u.lp(-1, u.dp(64), 0, 22));
        torchLabel();
        bar();
        Ui.setRoot(this, root, u.bg);
    }

    private View person(Store.Person p, boolean tile) {
        PersonButton b = new PersonButton(this, p.hold ? Store.get(this).holdMs() : 0, () -> call(p),
            () -> Voice.hint("กดค้างไว้ เพื่อโทรหา " + p.name));
        b.setBackground(u.box(u.card));
        b.setClipToOutline(true);
        b.setContentDescription("โทรหา " + p.name + (p.hold ? " กดค้าง" : ""));
        LinearLayout names = u.col();
        TextView n = u.text(p.name, tile ? 26 : 32, u.ink);
        n.setMaxLines(1);
        names.addView(n);
        if (p.hold) names.addView(u.text("กดค้าง", 18, u.ink));
        View face = u.face(p.i);
        int pad = u.dp(9);
        b.setPadding(pad, pad, pad, pad);
        if (tile) {
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.addView(face, new LinearLayout.LayoutParams(u.dp(120), 0, 1));
            b.addView(names);
        } else {
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.addView(face, new LinearLayout.LayoutParams(u.dp(92), -1));
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-2, -2);
            q.leftMargin = u.dp(16);
            n.setGravity(Gravity.START);
            b.addView(names, q);
        }
        return b;
    }

    private void call(Store.Person p) {
        if (!p.callable()) { Voice.hint("ยังไม่ได้ตั้งเบอร์ของ " + p.name); toast("ยังไม่ได้ตั้งเบอร์"); return; }
        Ui.buzz(this, 80);
        if (!Dialer.call(this, p.number)) { Voice.hint("โทรไม่ได้ ให้ผู้ดูแลตรวจเครื่อง"); toast("โทรไม่ได้ ให้ผู้ดูแลตรวจสิทธิ์"); }
    }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show(); }

    private void bar() {
        if (clock == null) return;
        clock.setText(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
        power.setText(App.battery < 0 ? "" : (App.charging ? "ชาร์จอยู่ " : "แบต ") + App.battery + "%");
    }

    private void torchLabel() {
        if (torch == null) return;
        boolean on = Torch.on();
        int fill = on ? (u.light ? u.ink : Ui.PALE) : u.bg, col = on ? u.bg : u.ink;
        torch.removeAllViews();
        torch.setBackground(u.box(fill));
        torch.addView(u.icon(R.drawable.ic_torch, col), new LinearLayout.LayoutParams(u.dp(34), u.dp(34)));
        TextView t = u.text(on ? "ไฟฉาย เปิดอยู่" : "ไฟฉาย", 22, col);
        t.setPadding(u.dp(12), 0, 0, 0);
        torch.addView(t);
        torch.setContentDescription(on ? "ไฟฉาย เปิดอยู่" : "ไฟฉาย ปิดอยู่");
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

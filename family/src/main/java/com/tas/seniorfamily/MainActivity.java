package com.tas.seniorfamily;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.tas.seniornet.Calls;
import com.tas.seniornet.Pair;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** His picture and one button. The app itself chooses internet or SIM. The settings are the second page. */
public class MainActivity extends Activity {
    private final App app = App.me;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Kit k = new Kit(this);
    private final Runnable ask = this::ask, page = this::draw;
    private boolean setup, callWaits;
    private long pressed;
    private EditText code, name, number;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); setup = app.link() == null; }

    @Override protected void onStart() {
        super.onStart();
        app.ui = page;
        app.refresh();
        page();
        ask.run();
    }

    @Override protected void onStop() {
        super.onStop();
        app.left(page);
        h.removeCallbacksAndMessages(null);
    }

    @Override public void onBackPressed() { if (setup && app.link() != null) { keep(); setup = false; page(); } else super.onBackPressed(); }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }
    private void draw() { if (!setup) page(); }
    private void page() { if (setup) settings(); else home(); }

    /** How is his phone? Asked when this page opens and every minute while it is open. */
    private void ask() {
        h.removeCallbacks(ask);
        if (Calls.get() != null && Calls.get().state() == Calls.State.IDLE && System.currentTimeMillis() - app.p.getLong("asked", 0) > 30_000) {
            app.p.edit().putLong("asked", System.currentTimeMillis()).apply();
            Calls.get().ask(App.DAD);
        }
        draw(); // what is shown gets older
        h.postDelayed(ask, 60_000);
    }

    // ---- first page ----
    private void home() {
        LinearLayout r = k.col(Kit.PAPER);
        r.setPadding(k.dp(20), k.dp(14), k.dp(20), k.dp(20));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(k.text(app.dad(), 24, Kit.INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(k.button("ตั้งค่า", 0, 0x00000000, Kit.INK, 0, 16, false, () -> { setup = true; page(); }));
        r.addView(top);

        LinearLayout card = k.col(0);
        card.setBackground(k.plate(Kit.WHITE, 0, 20));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(k.dp(20), k.dp(20), k.dp(20), k.dp(16));
        card.addView(k.face(240));
        card.setOnClickListener(v -> call());
        card.setContentDescription("รูป" + app.dad());
        long seen = app.p.getLong("seen", 0), at = app.p.getLong("troubleAt", 0);
        boolean main = Trouble.main(app), bad = main && System.currentTimeMillis() - at < 24 * 3_600_000L;
        if (main && seen > 0) { // only for the one who looks after the phones
            int bat = app.p.getInt("battery", -1);
            TextView t = k.text("แบต " + (bat < 0 ? "-" : bat + "%") + (app.p.getBoolean("charging", false) ? " ⚡" : "") + "  ติดต่อได้ล่าสุด " + Trouble.time(seen), 16, Kit.SOFT, false);
            t.setGravity(Gravity.CENTER);
            card.addView(t, k.wide(14));
        }
        r.addView(card, k.wide(10));
        TextView note = k.text(bad ? "แจ้งปัญหา " + Trouble.time(at) + "\n" + app.p.getString("trouble", "") : seen == 0 ? "กำลังติดต่อเครื่องของ" + app.dad() + "ครั้งแรก" : "", 17, 0xFF92400E, true);
        note.setGravity(Gravity.CENTER);
        r.addView(note, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean busy = Calls.get() != null && Calls.get().state() != Calls.State.IDLE;
        LinearLayout go = busy ? k.button("กลับไปที่สาย", R.drawable.ic_phone, Kit.GREEN, Kit.WHITE, 0, 26, false, () -> startActivity(new Intent(this, CallActivity.class)))
            : k.button("โทรหา" + app.dad(), R.drawable.ic_phone, Kit.GREEN, Kit.WHITE, 0, 26, false, this::call);
        go.setMinimumHeight(k.dp(104));
        r.addView(go, k.wide(0));
        k.show(r, Kit.PAPER);
    }

    private void call() {
        if (SystemClock.elapsedRealtime() - pressed < 1500) return; // one call for a double tap
        pressed = SystemClock.elapsedRealtime();
        app.fresh();
        if (!app.mic() && !callWaits) { callWaits = true; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE}, 1); return; }
        callWaits = false;
        if (!App.debug && getSystemService(android.media.AudioManager.class).getMode() != android.media.AudioManager.MODE_NORMAL) { toast("กำลังใช้สายอื่นอยู่"); return; }
        if (app.mic() && Calls.get() != null && Calls.get().online() && Calls.get().call(App.DAD) != null) startActivity(new Intent(this, CallActivity.class));
        else { app.sim(); Trouble.local(app, "ต่อเน็ตไม่ได้ตอนโทรหา" + app.dad() + " จึงโทรผ่านซิม", 6); }
    }

    // ---- settings ----
    private void settings() {
        LinearLayout r = k.col(Kit.PAPER);
        r.setPadding(k.dp(20), k.dp(18), k.dp(20), k.dp(40));
        boolean linked = app.link() != null;
        r.addView(k.text(linked ? "ตั้งค่า" : "เชื่อมกับเครื่องคุณพ่อ", 26, Kit.INK, true));
        if (!linked) {
            r.addView(k.text("คัดลอกข้อความรหัสเชื่อมที่ได้รับทาง LINE ทั้งข้อความ แล้วกดปุ่มนี้ ทำครั้งเดียว", 16, Kit.SOFT, false), k.wide(8));
            r.addView(k.button("วางรหัสที่คัดลอกไว้", 0, Kit.GREEN, Kit.WHITE, 0, 20, false, this::paste), k.wide(14));
            code = field(r, "หรือพิมพ์รหัส SP1-...", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            r.addView(k.button("เชื่อมด้วยรหัสที่พิมพ์", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, () -> link(code.getText().toString())), k.wide(8));
            ScrollView v = new ScrollView(this);
            v.addView(r);
            k.show(v, Kit.PAPER);
            return;
        }
        r.addView(k.text("ให้สายเข้าดังได้แน่นอน", 20, Kit.INK, true), k.wide(18));
        boolean all = row(r, "ไมโครโฟน", app.mic(), () -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2));
        all &= row(r, "โทรผ่านซิมเองเมื่อเน็ตไม่ติด", checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED, () -> requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, 2));
        all &= row(r, "แจ้งเตือนสายเข้า", getSystemService(NotificationManager.class).areNotificationsEnabled(), () -> {
            if (Build.VERSION.SDK_INT >= 33 && shouldAsk()) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            else open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        });
        if (Build.VERSION.SDK_INT >= 34) all &= row(r, "ขึ้นเต็มจอตอนมีสาย", getSystemService(NotificationManager.class).canUseFullScreenIntent(), () -> open(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, mine())));
        all &= row(r, "ทำงานตอนปิดจอ", getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()), this::unrestricted);
        r.addView(k.text(all ? "อนุญาตครบแล้ว" : "แตะข้อที่ยังไม่ได้ แล้วกดอนุญาต", 15, all ? Kit.GREEN : 0xFF92400E, true), k.wide(8));
        r.addView(k.text("OPPO, vivo, Xiaomi และ Realme ต้องเปิดเอง: แตะปุ่มนี้ แล้วเปิด \"เริ่มอัตโนมัติ\" หรือ \"ทำงานเบื้องหลัง\"", 15, Kit.SOFT, false), k.wide(12));
        r.addView(k.button("เปิดหน้าข้อมูลแอป", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, () -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, mine()))), k.wide(8));

        r.addView(k.text("คนที่โทรหา", 20, Kit.INK, true), k.wide(24));
        name = field(r, "ชื่อที่เรียก", app.dad(), InputType.TYPE_CLASS_TEXT);
        number = field(r, "เบอร์ของเครื่องนั้น สำหรับโทรผ่านซิม", app.number(), InputType.TYPE_CLASS_PHONE);
        ImageView face = k.face(110);
        r.addView(face);
        r.addView(k.button("เลือกรูป", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, () -> { keep(); pick(); }), k.wide(8));
        r.addView(k.button("เสร็จแล้ว", 0, Kit.GREEN, Kit.WHITE, 0, 20, false, () -> { keep(); setup = false; page(); }), k.wide(18));
        r.addView(k.button("ยกเลิกการเชื่อม", 0, Kit.WHITE, 0xFFB91C1C, 0xFFB91C1C, 16, false, () -> new AlertDialog.Builder(this).setTitle("ยกเลิกการเชื่อม?")
            .setMessage("จะโทรผ่านเน็ตไม่ได้ จนกว่าจะวางรหัสใหม่").setNegativeButton("ไม่", null).setPositiveButton("ยกเลิกการเชื่อม", (d, w) -> { app.p.edit().remove("link").remove("seen").commit(); app.refresh(); page(); }).show()), k.wide(30));
        ScrollView v = new ScrollView(this);
        v.addView(r);
        k.show(v, Kit.PAPER);
    }

    @android.annotation.TargetApi(33)
    private boolean shouldAsk() { return !app.p.getBoolean("askedNotify", false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS); }
    private Uri mine() { return Uri.parse("package:" + getPackageName()); }
    private void open(Intent i) { keep(); try { startActivity(i); } catch (RuntimeException e) { toast("เครื่องนี้เปิดหน้านี้ไม่ได้"); } }
    @android.annotation.SuppressLint("BatteryLife") // a call must ring while the phone sleeps
    private void unrestricted() { open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, mine())); }

    private boolean row(LinearLayout r, String what, boolean good, Runnable fix) {
        LinearLayout b = k.button((good ? "✓  " : "✕  ") + what + (good ? "  ได้แล้ว" : "  แตะเพื่ออนุญาต"), 0, Kit.WHITE, good ? Kit.GREEN : 0xFF92400E, 0, 17, false, good ? () -> {} : fix);
        b.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(b, k.wide(8));
        return good;
    }

    private EditText field(LinearLayout r, String label, String value, int type) {
        r.addView(k.text(label, 15, Kit.SOFT, false), k.wide(12));
        EditText e = new EditText(this);
        e.setText(value);
        e.setInputType(type);
        e.setTextSize(19);
        e.setTextColor(Kit.INK);
        e.setContentDescription(label);
        r.addView(e);
        return e;
    }

    private void keep() {
        if (name == null || number == null) return;
        String n = name.getText().toString().trim();
        app.p.edit().putString("name", n.isEmpty() ? "คุณพ่อ" : n).putString("number", number.getText().toString().replaceAll("[^0-9+]", "")).apply();
    }

    private void paste() {
        ClipData d = getSystemService(ClipboardManager.class).getPrimaryClip();
        link(d == null || d.getItemCount() == 0 ? "" : String.valueOf(d.getItemAt(0).coerceToText(this)));
    }

    private void link(String text) {
        Pair p = Pair.parse(text);
        if (p == null) { toast("ไม่พบรหัสที่ถูกต้อง คัดลอกข้อความมาใหม่ทั้งข้อความ"); return; }
        android.content.SharedPreferences.Editor e = app.p.edit().putString("link", p.code()).remove("asked");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("เบอร์\\s*([+0-9][0-9 -]{8,})").matcher(text);
        if (m.find()) e.putString("number", m.group(1).replaceAll("[^0-9+]", "")); // comes with the code
        e.commit();
        name = number = null;
        app.refresh();
        toast("เชื่อมแล้ว");
        page();
        java.util.List<String> ask = new java.util.ArrayList<>(java.util.Arrays.asList(Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE));
        if (Build.VERSION.SDK_INT >= 33) ask.add(Manifest.permission.POST_NOTIFICATIONS);
        ask.removeIf(x -> checkSelfPermission(x) == PackageManager.PERMISSION_GRANTED);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 2);
    }

    private void pick() {
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 9); }
        catch (RuntimeException e) { toast("เครื่องนี้เลือกรูปไม่ได้"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req != 9 || res != RESULT_OK || d == null || d.getData() == null) return;
        Uri u = d.getData();
        new Thread(() -> {
            boolean ok = false;
            File tmp = new File(getFilesDir(), "face.tmp");
            try {
                Bitmap b = small(u);
                try (FileOutputStream o = new FileOutputStream(tmp)) { ok = b.compress(Bitmap.CompressFormat.JPEG, 88, o); }
                ok &= tmp.renameTo(app.face());
            } catch (IOException | RuntimeException e) { /* told below */ }
            boolean good = ok;
            runOnUiThread(() -> { if (!good) toast("เปิดรูปนี้ไม่ได้ ลองรูปอื่น"); if (!isDestroyed()) page(); });
        }).start();
    }

    private Bitmap small(Uri u) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), u), (x, info, s) -> {
            x.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int most = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            if (most > 900) x.setTargetSize(Math.max(1, info.getSize().getWidth() * 900 / most), Math.max(1, info.getSize().getHeight() * 900 / most));
        });
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inSampleSize = 4;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            Bitmap b = android.graphics.BitmapFactory.decodeStream(in, null, o);
            if (b == null) throw new IOException("no picture");
            return b;
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (p.length > 0 && p[0].endsWith("POST_NOTIFICATIONS")) app.p.edit().putBoolean("askedNotify", true).apply();
        if (callWaits) { pressed = 0; call(); return; } // without the microphone it goes by SIM
        page();
    }
}

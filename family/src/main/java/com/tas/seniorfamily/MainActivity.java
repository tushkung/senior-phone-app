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
    private EditText code, name, number, name2, number2;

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
        boolean main = Trouble.main(app), two = app.second();
        java.util.List<Object[]> bad = main ? Trouble.open(app) : java.util.Collections.emptyList();
        card.addView(k.face(bad.isEmpty() ? 240 : two ? 100 : 150)); // the card with the problem needs the room
        card.setOnClickListener(v -> call(App.DAD));
        card.setContentDescription("รูป" + app.dad());
        long seen = app.p.getLong("seen", 0);
        if (main && seen > 0) { // only for the one who looks after the phones
            int bat = app.p.getInt("battery", -1);
            TextView t = k.text("แบต " + (bat < 0 ? "-" : bat + "%") + (app.p.getBoolean("charging", false) ? " ⚡" : "") + "  ติดต่อได้ล่าสุด " + Trouble.time(seen), 16, Kit.SOFT, false);
            t.setGravity(Gravity.CENTER);
            card.addView(t, k.wide(14));
        }
        r.addView(card, k.wide(10));
        ScrollView middle = new ScrollView(this);
        middle.setFillViewport(true);
        LinearLayout in = k.col(0);
        in.setGravity(Gravity.CENTER);
        in.setPadding(0, k.dp(6), 0, k.dp(6));
        if (!bad.isEmpty()) in.addView(problem(bad), k.wide(0));
        else if (seen == 0) {
            TextView note = k.text("กำลังติดต่อเครื่องของ" + app.dad() + "ครั้งแรก", 17, 0xFF92400E, true);
            note.setGravity(Gravity.CENTER);
            in.addView(note);
        }
        middle.addView(in);
        r.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean busy = Calls.get() != null && Calls.get().state() != Calls.State.IDLE;
        LinearLayout go = busy ? k.button("กลับไปที่สาย", R.drawable.ic_phone, Kit.GREEN, Kit.WHITE, 0, 26, false, () -> startActivity(new Intent(this, CallActivity.class)))
            : k.button("โทรหา" + app.dad(), R.drawable.ic_phone, Kit.GREEN, Kit.WHITE, 0, 26, false, () -> call(App.DAD));
        if (two && !busy) {
            LinearLayout b = k.button("โทรหา" + app.name(App.SECOND), 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 20, false, () -> call(App.SECOND));
            LinearLayout.LayoutParams f = new LinearLayout.LayoutParams(k.dp(44), k.dp(44));
            f.rightMargin = k.dp(12);
            b.addView(k.face(44, App.SECOND), 0, f);
            r.addView(b, k.wide(0));
        }
        go.setMinimumHeight(k.dp(104));
        r.addView(go, k.wide(two && !busy ? 12 : 0));
        k.show(r, Kit.PAPER);
    }

    /** One problem at a time, where the eye already looks, and one button that takes it away. */
    private LinearLayout problem(java.util.List<Object[]> all) {
        String text = (String) all.get(0)[1];
        LinearLayout c = k.col(0);
        c.setBackground(k.plate(0xFFFFF7ED, 0xFFFDBA74, 14));
        c.setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(14));
        TextView t = k.text("แจ้งปัญหา " + Trouble.time((long) all.get(0)[0]), 17, 0xFF7C2D12, true), w = k.text(text, 16, 0xFF7C2D12, false);
        t.setGravity(Gravity.CENTER);
        w.setGravity(Gravity.CENTER);
        android.text.util.Linkify.addLinks(w, java.util.regex.Pattern.compile("(?<![0-9])0[0-9]{8,9}(?![0-9])"), "tel:"); // a number that did not ring there can be called back from here
        c.addView(t);
        c.addView(w, k.wide(4));
        c.addView(k.button("✓  รับทราบ", 0, Kit.WHITE, 0xFF7C2D12, 0xFFFDBA74, 17, false, () -> { Trouble.seen(app, text); page(); }), k.wide(12));
        if (all.size() > 1) {
            TextView n = k.text("ยังมีอีก " + (all.size() - 1) + " เรื่อง", 14, 0xFF7C2D12, false);
            n.setGravity(Gravity.CENTER);
            c.addView(n, k.wide(8));
        }
        return c;
    }

    private int asked;
    private void call(int who) {
        if (SystemClock.elapsedRealtime() - pressed < 1500) return; // one call for a double tap
        pressed = SystemClock.elapsedRealtime();
        app.fresh();
        if (!app.mic() && !callWaits) { callWaits = true; asked = who; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE}, 1); return; }
        callWaits = false;
        if (!App.debug && getSystemService(android.media.AudioManager.class).getMode() != android.media.AudioManager.MODE_NORMAL) { toast("กำลังใช้สายอื่นอยู่"); return; }
        if (app.mic() && Calls.get() != null && Calls.get().online() && Calls.get().linked(who) && Calls.get().call(who) != null) startActivity(new Intent(this, CallActivity.class));
        else {
            app.sim(who);
            if (app.link(who) != null) Trouble.local(app, "ต่อเน็ตไม่ได้ตอนโทรหา" + app.name(who) + " จึงโทรผ่านซิม", 6);
            else if (!app.last.isEmpty()) toast(app.last);
        }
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
        number = field(r, "เบอร์ของเครื่องนั้น สำหรับโทรผ่านซิม", app.number(App.DAD), InputType.TYPE_CLASS_PHONE);
        ImageView face = k.face(110);
        r.addView(face);
        r.addView(k.button("เลือกรูป", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, () -> { keep(); pick(App.DAD); }), k.wide(8));
        second(r);
        r.addView(k.button("เสร็จแล้ว", 0, Kit.GREEN, Kit.WHITE, 0, 20, false, () -> { keep(); setup = false; page(); }), k.wide(18));
        r.addView(k.button("ยกเลิกการเชื่อมกับเครื่อง" + app.dad(), 0, Kit.WHITE, 0xFFB91C1C, 0xFFB91C1C, 16, false, () -> new AlertDialog.Builder(this).setTitle("ยกเลิกการเชื่อมกับเครื่อง" + app.dad() + "?")
            .setMessage("จะโทรผ่านเน็ตไม่ได้ จนกว่าจะวางรหัสใหม่").setNegativeButton("ไม่", null).setPositiveButton("ยกเลิกการเชื่อม", (d, w) -> { app.p.edit().remove("link").remove("seen").commit(); app.refresh(); page(); }).show()), k.wide(30));
        ScrollView v = new ScrollView(this);
        v.addView(r);
        k.show(v, Kit.PAPER);
    }

    /** Another family phone. A name and a number are enough; with a code the calls go over the internet first. */
    private void second(LinearLayout r) {
        int who = App.SECOND;
        r.addView(k.text("คนที่สอง (ไม่ใส่ก็ได้)", 20, Kit.INK, true), k.wide(28));
        name2 = field(r, "ชื่อคนที่สอง", app.p.getString("name2", ""), InputType.TYPE_CLASS_TEXT);
        number2 = field(r, "เบอร์คนที่สอง", app.number(who), InputType.TYPE_CLASS_PHONE);
        r.addView(k.face(80, who));
        r.addView(k.button("เลือกรูปคนที่สอง", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, () -> { keep(); pick(who); }), k.wide(8));
        boolean on = app.link(who) != null, mine = app.p.getBoolean("host2", false);
        r.addView(k.text(on ? mine ? "โทรผ่านเน็ต: มีรหัสแล้ว อีกเครื่องต้องวางรหัสนี้ด้วย ถ้าจะเปลี่ยนเป็นคนอื่น ให้ลบคนนี้ก่อน" : "โทรผ่านเน็ต: เชื่อมแล้ว ถ้าจะเปลี่ยนเป็นคนอื่น ให้ลบคนนี้ก่อน"
            : "ใส่แค่ชื่อกับเบอร์ก็โทรผ่านซิมได้ ถ้าอยากโทรผ่านเน็ต ให้เครื่องหนึ่งส่งรหัส อีกเครื่องวางรหัส", 15, Kit.SOFT, false), k.wide(12));
        if (!on || mine) r.addView(k.button(on ? "ส่งรหัสให้คนที่สองอีกครั้ง" : "ส่งรหัสให้คนที่สอง", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, this::share), k.wide(8));
        if (!on) r.addView(k.button("วางรหัสจากคนที่สอง", 0, Kit.WHITE, Kit.INK, 0xFF94A3B8, 17, false, this::pasteSecond), k.wide(8));
        // Code, name, number and picture go together, so the code of one person never stays with the number of another.
        if (app.second()) r.addView(k.button("ลบคนที่สอง", 0, Kit.WHITE, 0xFFB91C1C, 0xFFB91C1C, 16, false, () -> new AlertDialog.Builder(this).setTitle("ลบคนที่สอง?")
            .setMessage("ชื่อ เบอร์ รูป และการเชื่อมของคนนี้จะถูกลบ").setNegativeButton("ไม่", null).setPositiveButton("ลบ", (d, w) -> {
                name2 = number2 = null;
                keep();
                app.p.edit().remove("link2").remove("host2").remove("name2").remove("number2").commit();
                if (!app.face(App.SECOND).delete()) android.util.Log.i("SeniorNet", "no picture");
                app.refresh();
                page();
            }).show()), k.wide(8));
    }

    private void share() {
        keep();
        if (app.link(App.SECOND) == null) { app.p.edit().putString("link2", Pair.fresh().code()).putBoolean("host2", true).commit(); app.refresh(); }
        String t = TOGETHER + " เปิดแอปโทรหาพ่อ > ตั้งค่า > คนที่สอง > วางรหัสจากคนที่สอง\n" + app.p.getString("link2", "") + "\nรหัสนี้คือกุญแจ อย่าส่งต่อให้คนอื่น";
        page();
        try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "ส่งรหัสให้คนที่สอง")); }
        catch (RuntimeException e) { toast("เครื่องนี้ส่งข้อความไม่ได้"); }
    }

    private static final String TOGETHER = "รหัสโทรหากันในครอบครัว";
    private String clip() {
        ClipData d = getSystemService(ClipboardManager.class).getPrimaryClip();
        return d == null || d.getItemCount() == 0 ? "" : String.valueOf(d.getItemAt(0).coerceToText(this));
    }

    private void pasteSecond() {
        keep();
        String text = clip();
        Pair p = Pair.parse(text);
        if (p == null || !text.contains(TOGETHER)) { toast("ไม่พบรหัสจากคนที่สอง คัดลอกข้อความมาใหม่ทั้งข้อความ"); return; }
        app.p.edit().putString("link2", p.code()).remove("host2").commit();
        app.refresh();
        toast("เชื่อมแล้ว");
        page();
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

    private static String digits(EditText e) { return e.getText().toString().replaceAll("[^0-9+]", ""); }
    private void keep() {
        if (name == null || number == null) return;
        String n = name.getText().toString().trim();
        app.p.edit().putString("name", n.isEmpty() ? "คุณพ่อ" : n).putString("number", digits(number)).apply();
        if (name2 != null) app.p.edit().putString("name2", name2.getText().toString().trim()).putString("number2", digits(number2)).apply();
    }

    private void paste() {
        link(clip());
    }

    private void link(String text) {
        Pair p = Pair.parse(text);
        if (p == null) { toast("ไม่พบรหัสที่ถูกต้อง คัดลอกข้อความมาใหม่ทั้งข้อความ"); return; }
        if (text.contains(TOGETHER)) { toast("รหัสนี้ของคนที่สอง ต้องเชื่อมกับเครื่องคุณพ่อก่อน"); return; }
        android.content.SharedPreferences.Editor e = app.p.edit().putString("link", p.code()).remove("asked");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("เบอร์\\s*([+0-9][0-9 -]{8,})").matcher(text);
        if (m.find()) e.putString("number", m.group(1).replaceAll("[^0-9+]", "")); // comes with the code
        e.commit();
        name = number = name2 = number2 = null;
        app.refresh();
        toast("เชื่อมแล้ว");
        page();
        java.util.List<String> ask = new java.util.ArrayList<>(java.util.Arrays.asList(Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE));
        if (Build.VERSION.SDK_INT >= 33) ask.add(Manifest.permission.POST_NOTIFICATIONS);
        ask.removeIf(x -> checkSelfPermission(x) == PackageManager.PERMISSION_GRANTED);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 2);
    }

    private void pick(int who) {
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 9 + who); }
        catch (RuntimeException e) { toast("เครื่องนี้เลือกรูปไม่ได้"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req != 9 && req != 10 || res != RESULT_OK || d == null || d.getData() == null) return;
        Uri u = d.getData();
        new Thread(() -> {
            boolean ok = false;
            File tmp = new File(getFilesDir(), "face.tmp");
            try {
                Bitmap b = small(u);
                try (FileOutputStream o = new FileOutputStream(tmp)) { ok = b.compress(Bitmap.CompressFormat.JPEG, 88, o); }
                ok &= tmp.renameTo(app.face(req - 9));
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
        if (callWaits) { pressed = 0; call(asked); return; } // without the microphone it goes by SIM
        page();
    }
}

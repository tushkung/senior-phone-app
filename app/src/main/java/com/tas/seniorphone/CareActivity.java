package com.tas.seniorphone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Everything the caregiver sets. PIN first; leaving the page locks it again. */
public class CareActivity extends Activity {
    private static final int PHOTO = 100, VOICE = 200, ROLE = 300, SETUP = 400, PILLS = 500;
    private static final int MENU = 0, READY = 1, FAMILY = 2, MEDS = 3, SCREEN = 4, SOUND = 5, SAFETY = 6, HISTORY = 99;
    private int part = MENU, item = -1; // the page that is open; item: one person or one medicine time
    private Store s;
    private LinearLayout list;
    private boolean open, away, working, front;
    private long awaySince;
    private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        s = Store.get(this);
        pinPage();
    }

    @Override protected void onStop() {
        super.onStop();
        if (!away && !isChangingConfigurations()) finish();
    }

    @Override protected void onResume() {
        super.onResume();
        front = true;
        if (away && android.os.SystemClock.elapsedRealtime() - awaySince > 600_000) { finish(); return; } // left open: PIN again
        if (away && open) { away = false; Voice.check(); Reminders.scheduleAll(this); page(); }
    }

    @Override protected void onPause() { super.onPause(); front = false; }

    /** The next page that covers this one was opened from here, so coming back needs no PIN. */
    private void leaving() { away = true; awaySince = android.os.SystemClock.elapsedRealtime(); }

    private void tryMedicine(int i) {
        if (CallHub.busy()) { toast("วางสายก่อน แล้วลองใหม่"); return; }
        leaving();
        Reminders.tryNow(this, i);
        list.postDelayed(() -> { if (front) away = false; }, 4000); // the trial page did not open
    }

    // ---- small view helpers ----
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }

    /** secret: PIN and phone numbers stay out of screenshots; the other pages may be shown to a helper. */
    private void start(boolean secret) {
        if (secret) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(18), dp(12), dp(18), dp(40));
        ScrollView v = new ScrollView(this);
        v.addView(list);
        Ui.setRoot(this, v, 0xFFFFFFFF);
    }

    private TextView text(String t, int size, boolean bold) {
        TextView x = new TextView(this);
        x.setText(t);
        x.setTextSize(size);
        x.setTextColor(0xFF171717);
        if (bold) x.setTypeface(null, android.graphics.Typeface.BOLD);
        x.setPadding(0, dp(bold ? 22 : 4), 0, dp(4));
        list.addView(x);
        return x;
    }

    private Button button(String t, Runnable r) {
        Button x = new Button(this);
        x.setText(t);
        x.setAllCaps(false);
        x.setTextSize(17);
        x.setMinHeight(dp(52));
        x.setOnClickListener(v -> r.run());
        list.addView(x);
        return x;
    }

    private EditText field(String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(type);
        e.setTextSize(18);
        e.setMinHeight(dp(48));
        list.addView(e);
        return e;
    }

    private CheckBox check(String t, boolean v, Consumer<Boolean> f) {
        CheckBox c = new CheckBox(this);
        c.setText(t);
        c.setTextSize(17);
        c.setMinHeight(dp(48));
        c.setChecked(v);
        if (f != null) c.setOnCheckedChangeListener((x, k) -> f.accept(k));
        list.addView(c);
        return c;
    }

    /** Sensors that work while the screen is off: they decide whether picking the phone up could light it. */
    private String wakeSensors() {
        StringBuilder b = new StringBuilder();
        for (android.hardware.Sensor x : getSystemService(android.hardware.SensorManager.class).getSensorList(android.hardware.Sensor.TYPE_ALL))
            if (x.isWakeUpSensor()) b.append(b.length() == 0 ? "" : ", ").append(x.getStringType().replace("android.sensor.", "")).append(" (").append(x.getType()).append(")");
        return b.length() == 0 ? "ไม่มี" : b.toString();
    }

    private void leave(Intent i, int code) {
        leaving();
        try { startActivityForResult(i, code); }
        catch (RuntimeException e) { away = false; toast("เครื่องนี้เปิดหน้านี้ไม่ได้"); }
    }

    // ---- PIN ----
    private void pinPage() {
        start(true);
        boolean fresh = !s.hasPin();
        text(fresh ? "ตั้งรหัสผู้ดูแล" : "รหัสผู้ดูแล", 26, true);
        text(fresh ? "ตัวเลขอย่างน้อย 6 หลัก จดเก็บไว้ ถ้าลืมต้องล้างข้อมูลแอปแล้วตั้งใหม่" : "ใส่รหัสเพื่อเข้าตั้งค่า", 16, false);
        int type = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        EditText a = field("รหัส", "", type), again = fresh ? field("ใส่รหัสอีกครั้ง", "", type) : null;
        button("ตกลง", () -> {
            String p = a.getText().toString();
            if (again != null) {
                if (!p.matches("\\d{6,12}")) { toast("ต้องเป็นตัวเลข 6 ถึง 12 หลัก"); return; }
                if (!p.equals(again.getText().toString())) { toast("รหัสสองช่องไม่ตรงกัน"); return; }
                IO.execute(() -> { s.setPin(p); runOnUiThread(this::unlock); });
                return;
            }
            if (s.lockedFor() > 0) { toast("ใส่ผิดหลายครั้ง รออีก " + s.lockedFor() + " วินาที"); return; }
            if (working) return;
            working = true;
            a.setText("");
            IO.execute(() -> {
                boolean good = s.checkPin(p);
                runOnUiThread(() -> { working = false; if (good) unlock(); else toast("รหัสไม่ถูกต้อง"); });
            });
        });
        button("กลับ", this::finish);
    }

    private void unlock() {
        if (isFinishing() || isDestroyed()) return;
        open = true;
        page();
    }

    // ---- pages ----
    private void go(int part, int item) { this.part = part; this.item = item; page(); }

    @Override public void onBackPressed() {
        if (!open || part == MENU) { super.onBackPressed(); return; }
        go(item >= 0 ? part : MENU, -1);
    }

    /** Draws the page that is open again, for example after a value changed. */
    private void page() {
        start(part == FAMILY);
        switch (part) {
            case READY: ready(); break;
            case FAMILY: if (item >= 0) person(item); else family(); break;
            case MEDS: if (item == HISTORY) history(); else if (item >= 0) medicine(item); else medicines(); break;
            case SCREEN: screen(); break;
            case SOUND: sound(); break;
            case SAFETY: safety(); break;
            default: menu();
        }
    }

    private void head(String title) {
        button("‹  กลับ", this::onBackPressed);
        text(title, 26, true);
    }

    /** One line of a menu: a name, and below it what is set now. */
    private void line(String title, String now, boolean attention, Runnable r) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(android.view.Gravity.CENTER_VERTICAL);
        b.setMinimumHeight(dp(76));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(attention ? 0xFFFFF1DE : 0xFFF1F4F6);
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        TextView t = new TextView(this), n = new TextView(this);
        t.setText(title); t.setTextSize(20); t.setTextColor(0xFF171717); t.setTypeface(null, android.graphics.Typeface.BOLD);
        n.setText(now); n.setTextSize(16); n.setTextColor(attention ? 0xFF7A3E00 : 0xFF3E4A54);
        b.addView(t); b.addView(n);
        b.setClickable(true); b.setFocusable(true);
        b.setContentDescription(title + " " + now);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        list.addView(b, p);
    }

    private void menu() {
        text("ตั้งค่าเครื่อง", 26, true);
        List<String> bad = problems();
        line("ความพร้อมของเครื่อง", bad.isEmpty() ? "พร้อมใช้งาน" : "ต้องแก้: " + String.join(", ", bad), !bad.isEmpty(), () -> go(READY, -1));
        StringBuilder who = new StringBuilder();
        for (int i = 0; i < Store.PEOPLE; i++) if (s.person(i).on) who.append(who.length() == 0 ? "" : ", ").append(s.person(i).name);
        line("คนในครอบครัว", who.length() == 0 ? "ยังไม่ได้ใส่ใคร" : who.toString(), who.length() == 0, () -> go(FAMILY, -1));
        int on = 0, unsure = 0;
        for (int i = 0; i < Reminders.COUNT; i++) if (Reminders.on(this, i)) {
            on++;
            if (Reminders.day(this, i) == Reminders.today() && Reminders.state(this, i) == Reminders.UNSURE) unsure++;
        }
        boolean old = Reminders.oldOnes(this);
        line("เตือนกินยา", old ? "การเตือนแบบเดิมหยุดแล้ว ต้องตั้งเวลาใหม่" : on == 0 ? "ยังไม่ได้ตั้ง" : "เปิดอยู่ " + on + " ช่วง" + (unsure > 0 ? "  วันนี้ยังไม่ยืนยัน " + unsure : ""), old || unsure > 0, () -> go(MEDS, -1));
        line("หน้าจอและการกด", (s.lightTheme() ? "พื้นสว่าง" : "พื้นเข้ม") + "  กดค้าง " + s.holdMs() / 1000f + " วินาที", false, () -> go(SCREEN, -1));
        line("การโทรและเสียง", (s.autoSpeaker() ? "เปิดลำโพงเอง" : "ไม่เปิดลำโพงเอง") + (Voice.ready() ? "  เสียงไทยพร้อม" : "  ยังไม่มีเสียงไทย"), !Voice.ready(), () -> go(SOUND, -1));
        line("ฉุกเฉินและรหัส", s.real1669() ? "1669 โทรจริง" : "1669 โหมดทดสอบ กดแล้วไม่โทรจริง", !s.real1669(), () -> go(SAFETY, -1));
        button("เสร็จแล้ว กลับหน้าหลัก", this::finish);
    }

    /** What would keep the phone from doing its work, in a few words each. */
    private List<String> problems() {
        List<String> b = new ArrayList<>();
        RoleManager m = getSystemService(RoleManager.class);
        if (!m.isRoleHeld(RoleManager.ROLE_DIALER)) b.add("ยังไม่เป็นแอปโทรศัพท์หลัก");
        if (!m.isRoleHeld(RoleManager.ROLE_HOME)) b.add("ยังไม่เป็นหน้าหลัก");
        if (getSystemService(TelephonyManager.class).getSimState() != TelephonyManager.SIM_STATE_READY) b.add("ซิมไม่พร้อม");
        if (Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0) b.add("เปิดโหมดเครื่องบินอยู่");
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) b.add("ยังไม่ได้สิทธิ์โทรออก");
        if (!Reminders.exact(this)) b.add("ยังไม่ได้สิทธิ์เตือนยาตรงเวลา");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) b.add("ยังไม่ได้สิทธิ์แจ้งเตือน");
        android.media.AudioManager a = getSystemService(android.media.AudioManager.class);
        if (a.getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL || a.getStreamVolume(android.media.AudioManager.STREAM_RING) == 0) b.add("ปิดเสียงเรียกเข้าอยู่");
        if (a.getStreamVolume(android.media.AudioManager.STREAM_ALARM) == 0) b.add("ปิดเสียงเตือนยาอยู่");
        return b;
    }

    private void ready() {
        head("ความพร้อมของเครื่อง");
        role(RoleManager.ROLE_DIALER, "แอปโทรศัพท์หลัก");
        role(RoleManager.ROLE_HOME, "หน้าหลักของเครื่อง");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            button("อนุญาตการแจ้งเตือน", () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1));
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
            button("อนุญาตให้แอปโทรออก", () -> requestPermissions(new String[]{Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE}, 2));
        if (Build.VERSION.SDK_INT >= 31 && !Reminders.exact(this))
            button("อนุญาตให้เตือนยาตรงเวลา", () -> leave(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName())), 0));
        button("เปิดการตั้งค่า Android", () -> leave(new Intent(Settings.ACTION_SETTINGS), 0));
        button("เปลี่ยนหน้าหลักหรือแอปโทรศัพท์กลับเป็นของเดิม", () -> leave(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), 0));
        text("ตรวจเครื่อง", 20, true);
        text(diagnostics(), 16, false);
    }

    private void family() {
        head("คนในครอบครัว");
        for (int i = 0; i < Store.PEOPLE; i++) {
            int k = i;
            Store.Person p = s.person(i);
            line(p.name.isEmpty() ? "ปุ่มที่ " + (i + 1) + " ว่างอยู่" : p.name, !p.on ? "ไม่แสดง" : (p.more ? "อยู่หน้าคนอื่น" : "อยู่หน้าแรก") + (p.hold ? "  ต้องกดค้าง" : "  แตะครั้งเดียว") + (s.photo(i) == null ? "  ยังไม่มีรูป" : ""), p.on && s.photo(i) == null, () -> go(FAMILY, k));
        }
        text("ใส่ชื่อ เบอร์ และรูปครบในครั้งเดียว", 16, false);
        button("นำเข้าไฟล์ตั้งค่า", () -> leave(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), SETUP));
    }

    private void medicines() {
        head("เตือนกินยา");
        text("เปิดเฉพาะช่วงที่หมอหรือเภสัชกรสั่ง และตั้งเวลาตามนั้น", 16, false);
        for (int i = 0; i < Reminders.COUNT; i++) {
            int k = i;
            boolean unsure = Reminders.on(this, i) && Reminders.day(this, i) == Reminders.today() && Reminders.state(this, i) == Reminders.UNSURE;
            line(Reminders.NAME[i], Reminders.status(this, i), unsure, () -> go(MEDS, k));
        }
        if (Reminders.oldOnes(this)) button("ตั้งเวลายาครบทุกช่วงแล้ว", () -> { Reminders.allSet(this); page(); });
        button("ดูประวัติการกดยืนยัน", () -> go(MEDS, HISTORY));
    }

    private void history() {
        head("ประวัติเตือนยา");
        text("บอกได้แค่ว่ากดยืนยันหรือไม่ ไม่ได้ยืนยันว่ากินยาจริง ให้ดูกล่องยาประกอบ", 16, false);
        List<String> l = Reminders.history(this);
        if (l.isEmpty()) text("ยังไม่มีประวัติ", 17, false);
        for (String x : l) text(x, 17, false);
    }

    private void medicine(int i) {
        head(Reminders.NAME[i]);
        int at = Reminders.minute(this, i);
        EditText[] own = new EditText[1];
        check("เปิดเตือนช่วงนี้", Reminders.on(this, i), v -> { Reminders.save(this, i, v, Reminders.minute(this, i), own[0].getText().toString()); page(); });
        text(Reminders.status(this, i), 16, false);
        button("เวลา " + Reminders.clock(at) + " น. (แตะเพื่อเปลี่ยน)", () -> new TimePickerDialog(this, (x, h, m) -> {
            Reminders.save(this, i, Reminders.on(this, i), h * 60 + m, own[0].getText().toString());
            page();
        }, at / 60, at % 60, true).show());

        button("ลองเตือนตอนนี้ (ขึ้นว่าทดสอบ ไม่นับเป็นการกินยา)", () -> tryMedicine(i));

        text("รูปยาของช่วงนี้", 20, true);
        text("ถ่ายยาที่ต้องกินช่วงนี้รวมกันบนพื้นเรียบ จะขึ้นให้ดูตอนเตือน ถ้าหมอเปลี่ยนยา ต้องเปลี่ยนรูปด้วย", 16, false);
        android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeFile(s.medPhoto(i).getPath());
        if (b != null) {
            ImageView v = new ImageView(this);
            v.setImageBitmap(b);
            list.addView(v, new LinearLayout.LayoutParams(dp(150), dp(150)));
            button("ลบรูปยา", () -> { s.medPhoto(i).delete(); page(); });
        }
        button(b == null ? "เลือกรูปยา" : "เปลี่ยนรูปยา", () -> leave(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PILLS + i));

        text("เสียงเตือน", 20, true);
        own[0] = field("ข้อความที่ให้พูด (เว้นว่างไว้ก็ได้)", Reminders.own(this, i), InputType.TYPE_CLASS_TEXT);
        text("ถ้าเว้นว่าง จะพูดว่า " + (Reminders.own(this, i).isEmpty() ? Reminders.text(this, i) : "ข้อความมาตรฐานของช่วงนี้"), 16, false);
        button("บันทึกข้อความ", () -> { Reminders.save(this, i, Reminders.on(this, i), Reminders.minute(this, i), own[0].getText().toString()); toast("บันทึกแล้ว"); });
        button(s.voiceFile(i).exists() ? "เปลี่ยนไฟล์เสียงที่อัดไว้" : "ใช้เสียงที่อัดไว้แทน", () -> leave(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), VOICE + i));
        if (s.voiceFile(i).exists()) button("ลบไฟล์เสียง", () -> { s.voiceFile(i).delete(); page(); });
    }

    private void screen() {
        head("หน้าจอและการกด");
        check("พื้นสว่าง 2 คอลัมน์ (ไม่ติ๊ก = พื้นเข้ม)", s.lightTheme(), v -> s.p.edit().putBoolean("light", v).apply());
        check("จอเปิดค้างตอนเสียบชาร์จ (หรี่เอง 3 ทุ่ม ถึง 7 โมงเช้า)", s.stayOn(), v -> s.p.edit().putBoolean("stayOn", v).apply());
        button("เวลากดค้าง: " + s.holdMs() / 1000f + " วินาที (แตะเพื่อเปลี่ยน)", () -> {
            s.p.edit().putInt("holdMs", s.holdMs() >= 2000 ? 500 : s.holdMs() + 500).apply();
            page();
        });
    }

    private void sound() {
        head("การโทรและเสียง");
        check("เปิดลำโพงเองทุกสาย", s.autoSpeaker(), v -> s.p.edit().putBoolean("autoSpeaker", v).apply());
        check("พูดชื่อคนโทรเข้า", s.speakCaller(), v -> s.p.edit().putBoolean("speakCaller", v).apply());
        check("เตือนแบตเตอรี่ด้วยเสียง", s.speakBattery(), v -> s.p.edit().putBoolean("speakBattery", v).apply());
        if (!Voice.ready()) {
            text("เครื่องนี้ยังไม่มีเสียงพูดภาษาไทย ต่อ Wi-Fi แล้วกดปุ่มนี้ เลือกภาษาไทยเพื่อดาวน์โหลด", 16, false);
            button("ติดตั้งเสียงพูดภาษาไทย", () -> leave(new Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA), 0));
        }
        button("ลองฟังเสียงพูด", () -> { if (Voice.ready()) Voice.hint("ทดสอบเสียงพูดภาษาไทย"); else toast("เครื่องนี้ยังไม่มีเสียงภาษาไทย"); });
    }

    private void safety() {
        head("ฉุกเฉินและรหัส");
        text(s.real1669() ? "ปุ่ม 1669 ตอนนี้: โทรจริง" : "ปุ่ม 1669 ตอนนี้: โหมดทดสอบ กดแล้วไม่โทรจริง", 17, false);
        button(s.real1669() ? "เปลี่ยนเป็นโหมดทดสอบ" : "เปิดให้โทร 1669 จริง", this::switch1669);
        button("เปลี่ยนรหัสผู้ดูแล", this::changePin);
    }

    private void role(String r, String label) {
        RoleManager m = getSystemService(RoleManager.class);
        if (!m.isRoleAvailable(r)) { text(label + ": เครื่องนี้ไม่รองรับ", 17, false); return; }
        if (m.isRoleHeld(r)) { text(label + ": ตั้งแล้ว", 17, false); return; }
        button("ตั้งเป็น" + label, () -> leave(m.createRequestRoleIntent(r), ROLE));
    }

    private void person(int i) {
        Store.Person p = s.person(i);
        head("ปุ่มที่ " + (i + 1));
        ImageView v = new ImageView(this);
        if (s.photo(i) != null) v.setImageBitmap(s.photo(i)); else v.setImageResource(R.drawable.ic_person);
        v.setBackgroundColor(0xFF9A9A9A);
        list.addView(v, new LinearLayout.LayoutParams(dp(110), dp(110)));
        EditText name = field("ชื่อ", p.name, InputType.TYPE_CLASS_TEXT), num = field("เบอร์โทร", p.number, InputType.TYPE_CLASS_PHONE);
        CheckBox hold = check("ต้องกดค้างถึงจะโทร", p.hold, null), more = check("ย้ายไปหน้า ดูคนอื่น (กดเข้าไปอีกขั้นก่อนโทร)", p.more, null), on = check("แสดงปุ่มนี้", p.on || p.name.isEmpty(), null);
        Consumer<Boolean> save = loud -> {
            Store.Person x = s.person(i);
            x.name = name.getText().toString().trim();
            x.number = num.getText().toString();
            x.hold = hold.isChecked();
            x.more = more.isChecked();
            x.on = on.isChecked();
            if (x.on && (x.name.isEmpty() || !PhoneNum.validPersonal(x.number))) { if (loud) toast("ใส่ชื่อและเบอร์โทรให้ถูกต้องก่อน"); return; }
            for (int k = 0; k < Store.PEOPLE; k++)
                if (k != i && x.on && s.person(k).on && PhoneNum.same(s.person(k).number, x.number)) { toast("เบอร์ซ้ำกับปุ่มที่ " + (k + 1)); return; }
            s.savePerson(x);
            if (loud) toast("บันทึกแล้ว");
        };
        button("เลือกรูป", () -> {
            save.accept(false);
            leave(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PHOTO + i);
        });
        button("บันทึก", () -> save.accept(true));
    }

    private void switch1669() {
        boolean to = !s.real1669();
        new AlertDialog.Builder(this).setTitle(to ? "เปิดให้โทร 1669 จริง?" : "กลับเป็นโหมดทดสอบ?")
            .setMessage(to ? "ตั้งแต่นี้ กดปุ่ม 1669 แล้วยืนยัน จะโทรหาหน่วยแพทย์ฉุกเฉินจริง ห้ามกดเพื่อทดสอบ" : "ปุ่ม 1669 จะไม่โทรจริง ห้ามให้ผู้สูงอายุใช้ในโหมดนี้")
            .setNegativeButton("ยกเลิก", null)
            .setPositiveButton("ยืนยัน", (d, w) -> { s.p.edit().putBoolean("real1669", to).apply(); page(); }).show();
    }

    private void changePin() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle("รหัสใหม่ 6 ถึง 12 หลัก").setView(e).setNegativeButton("ยกเลิก", null).setPositiveButton("บันทึก", (d, w) -> {
            if (!e.getText().toString().matches("\\d{6,12}")) { toast("ต้องเป็นตัวเลข 6 ถึง 12 หลัก"); return; }
            String n = e.getText().toString();
            IO.execute(() -> { s.setPin(n); runOnUiThread(() -> toast("เปลี่ยนรหัสแล้ว")); });
        }).show();
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return "?"; }
    }

    private String diagnostics() {
        TelephonyManager t = getSystemService(TelephonyManager.class);
        int sim = t.getSimState();
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
        boolean plane = Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        return "รุ่น: " + Build.MODEL + " / Android " + Build.VERSION.RELEASE
            + "\nแอปเวอร์ชัน: " + version()
            + "\nแบตเตอรี่: " + App.battery + "%" + (App.charging ? " กำลังชาร์จ" : "")
            + "\nเซ็นเซอร์แบบ Wake-up: " + wakeSensors()
            + "\nซิม: " + (sim == TelephonyManager.SIM_STATE_READY ? "พร้อม" : "ไม่พร้อม (" + sim + ")")
            + "\nโหมดเครื่องบิน: " + (plane ? "เปิดอยู่ ต้องปิด" : "ปิด")
            + "\nสิทธิ์โทรออก: " + (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED ? "ได้แล้ว" : "ยังไม่ได้ ให้ตั้งเป็นแอปโทรศัพท์หลัก")
            + "\nเสียงเรียกเข้า: " + am.getStreamVolume(android.media.AudioManager.STREAM_RING) + "/" + am.getStreamMaxVolume(android.media.AudioManager.STREAM_RING)
            + (am.getRingerMode() == android.media.AudioManager.RINGER_MODE_NORMAL ? "" : " (ปิดเสียงอยู่)")
            + "\nเสียงเตือนยา: " + am.getStreamVolume(android.media.AudioManager.STREAM_ALARM) + "/" + am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)
            + "\nเสียงพูดไทย: " + (Voice.ready() ? "มี" : "ไม่มี")
            + "\nดับจอตอนแนบหู: " + (pm.isWakeLockLevelSupported(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) ? "รองรับ" : "ไม่รองรับ");
    }

    @Override protected void onActivityResult(int code, int result, Intent d) {
        super.onActivityResult(code, result, d);
        Uri u = result == RESULT_OK && d != null ? d.getData() : null;
        if (u == null) return;
        IO.execute(() -> {
            String said = "บันทึกไฟล์แล้ว";
            Runnable commit = null;
            try {
                if (code >= PHOTO && code < PHOTO + Store.PEOPLE) commit = s.importPhoto(code - PHOTO, u);
                else if (code >= VOICE && code < VOICE + Store.REMINDERS) s.importVoice(code - VOICE, u);
                else if (code >= PILLS && code < PILLS + Reminders.COUNT) s.importMedPhoto(code - PILLS, u);
                else if (code == SETUP) { commit = s.importSetup(u); said = "ตั้งค่าครบทุกคนแล้ว"; }
            } catch (IOException | RuntimeException e) { said = "เปิดไฟล์นี้ไม่ได้ ลองไฟล์อื่น"; }
            String done = said;
            Runnable go = commit;
            runOnUiThread(() -> {
                String t = done;
                if (go != null) try { go.run(); } catch (RuntimeException e) { t = "บันทึกไม่สำเร็จ ข้อมูลเดิมยังอยู่"; }
                if (isFinishing() || isDestroyed()) return; toast(t); if (open) page();
            });
        });
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (open) page();
    }
}

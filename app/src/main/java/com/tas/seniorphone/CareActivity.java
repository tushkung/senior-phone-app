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
    private static final int MENU = 0, READY = 1, FAMILY = 2, MEDS = 3, SCREEN = 4, SOUND = 5, SAFETY = 6, REPORT = 7, HISTORY = 99;
    /** One colour per group, on its bar and icon only. Orange and red are kept for things that need attention. */
    private static final int[] HUE = {0xFF475569, 0xFF475569, 0xFF1D4ED8, 0xFF7C3AED, 0xFF0E7490, 0xFF4338CA, 0xFF86198F, 0xFF475569};
    private static final int[] ICON = {0, R.drawable.ic_tick, R.drawable.ic_people, R.drawable.ic_pill, R.drawable.ic_press, R.drawable.ic_speaker, R.drawable.ic_ambulance, R.drawable.ic_report};
    private int part = MENU, item = -1; // the page that is open; item: one person or one medicine time
    private Store s;
    private LinearLayout list;
    private boolean open, away, working;
    private long stopped;
    private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        s = Store.get(this);
        pinPage();
    }

    @Override protected void onStop() {
        super.onStop();
        stopped = android.os.SystemClock.elapsedRealtime();
        if (!away && !ReminderActivity.trial() && !isChangingConfigurations()) finish();
    }

    @Override protected void onResume() {
        super.onResume();
        if (stopped > 0 && android.os.SystemClock.elapsedRealtime() - stopped > (away ? 600_000 : 120_000)) { finish(); return; } // left open: PIN again
        stopped = 0;
        if (away && open) { away = false; Voice.check(() -> { if (open && part == SOUND && !isFinishing() && !isDestroyed()) page(); }); Reminders.scheduleAll(this); page(); }
    }

    private void tryMedicine(int i) {
        if (CallHub.busy() || ReminderService.active()) { toast("มีสายหรือการเตือนจริงอยู่ ลองใหม่ภายหลัง"); return; }
        if (!Voice.ready()) toast("ยังไม่มีเสียงไทย การทดสอบนี้จึงไม่มีเสียง");
        Reminders.tryNow(this, i);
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

    /** A second choice: white with an outline. */
    private Button button(String t, Runnable r) { return button(t, 0xFFFFFFFF, 0xFF1F2933, r); }
    /** The main step of a page. */
    private Button strong(String t, Runnable r) { return button(t, 0xFF1D4ED8, 0xFFFFFFFF, r); }
    /** Changes something that matters, or deletes. */
    private Button careful(String t, Runnable r) { return button(t, 0xFFFFFFFF, 0xFFB91C1C, r); }

    private Button button(String t, int fill, int ink, Runnable r) {
        Button x = new Button(this);
        x.setText(t);
        x.setAllCaps(false);
        x.setTextSize(17);
        x.setTextColor(ink);
        x.setStateListAnimator(null);
        x.setPadding(dp(14), dp(8), dp(14), dp(8));
        x.setBackground(plate(fill, fill == 0xFFFFFFFF ? ink == 0xFF1F2933 ? 0xFF94A3B8 : ink : 0));
        x.setMinHeight(dp(52));
        x.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        list.addView(x, p);
        return x;
    }

    private android.graphics.drawable.Drawable plate(int fill, int edge) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(12));
        if (edge != 0) g.setStroke(dp(2), edge);
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000), g, null);
    }

    private ImageView icon(int id, int tint) {
        ImageView v = new ImageView(this);
        v.setImageResource(id);
        if (tint != 0) v.setColorFilter(tint);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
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
        away = true;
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
        strong("ตกลง", () -> {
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
            case REPORT: report(); break;
            default: menu();
        }
    }

    private void head(String title) {
        Button back = button("‹  กลับ", this::onBackPressed);
        back.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(48)));
        title(title, ICON[part], HUE[part], 24);
    }

    /** A heading with its picture. */
    private void title(String t, int icon, int tint, int size) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(android.view.Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(18), 0, dp(4));
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(dp(size + 6), dp(size + 6));
        q.rightMargin = dp(12);
        r.addView(icon(icon, tint), q);
        text(t, size, true);
        TextView x = (TextView) list.getChildAt(list.getChildCount() - 1);
        list.removeView(x);
        x.setPadding(0, 0, 0, 0);
        r.addView(x, new LinearLayout.LayoutParams(0, -2, 1));
        list.addView(r);
    }

    private void line(String title, String now, boolean attention, Runnable r) { line(title, title, now, attention, part, 0, r); }

    /** One line of a menu: a name, and below it what is set now. label: the full name for TalkBack. */
    private void line(String label, String title, String now, boolean attention, int group, int icon, Runnable r) {
        LinearLayout b = new LinearLayout(this), words = new LinearLayout(this);
        b.setGravity(android.view.Gravity.CENTER_VERTICAL);
        b.setMinimumHeight(dp(icon == 0 ? 64 : 74));
        b.setBackground(plate(0xFFF1F5F9, 0));
        b.setClipToOutline(true);
        View bar = new View(this);
        bar.setBackgroundColor(HUE[group]);
        b.addView(bar, new LinearLayout.LayoutParams(dp(5), -1));
        if (icon != 0) {
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(dp(30), dp(30));
            q.leftMargin = dp(14);
            b.addView(icon(icon, HUE[group]), q);
        }
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(14), dp(8), dp(10), dp(8));
        TextView t = new TextView(this), n = new TextView(this);
        t.setText(title); t.setTextSize(19); t.setTextColor(0xFF171717); t.setTypeface(null, android.graphics.Typeface.BOLD);
        n.setText(attention ? "⚠ " + now : now); n.setTextSize(15); n.setTextColor(attention ? 0xFF92400E : 0xFF3E4A54);
        if (attention) n.setTypeface(null, android.graphics.Typeface.BOLD);
        words.addView(t); words.addView(n);
        b.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams e = new LinearLayout.LayoutParams(dp(18), dp(18));
        e.rightMargin = dp(12);
        b.addView(icon(R.drawable.ic_next, 0xFF64748B), e);
        b.setClickable(true); b.setFocusable(true);
        b.setContentDescription(label + " " + now);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        list.addView(b, p);
    }

    /** A line of the first page, in the colour of the group that it opens. */
    private void group(int g, String title, String now, boolean attention) { line(title, title, now, attention, g, ICON[g], () -> go(g, -1)); }

    private void menu() {
        text("ตั้งค่าเครื่อง", 26, true);
        List<String> bad = problems(this);
        group(READY, "ความพร้อมของเครื่อง", bad.isEmpty() ? "พร้อมใช้งาน" : "ต้องแก้: " + String.join(", ", bad), !bad.isEmpty());
        StringBuilder who = new StringBuilder();
        for (int i = 0; i < Store.PEOPLE; i++) if (s.person(i).on) who.append(who.length() == 0 ? "" : ", ").append(s.person(i).name);
        group(FAMILY, "คนในครอบครัว", who.length() == 0 ? "ยังไม่ได้ใส่ใคร" : who.toString(), who.length() == 0);
        int on = 0, unsure = 0;
        for (int i = 0; i < Reminders.COUNT; i++) if (Reminders.on(this, i)) {
            on++;
            if (Reminders.day(this, i) == Reminders.today() && Reminders.state(this, i) == Reminders.UNSURE) unsure++;
        }
        boolean old = Reminders.oldOnes(this);
        group(MEDS, "เตือนกินยา", old ? "การเตือนแบบเดิมหยุดแล้ว ต้องตั้งเวลาใหม่" : on == 0 ? "ยังไม่ได้ตั้ง" : "เปิดอยู่ " + on + " ช่วง" + (unsure > 0 ? "  วันนี้ยังไม่ยืนยัน " + unsure : ""), old || unsure > 0);
        group(SCREEN, "หน้าจอและการกด", (s.lightTheme() ? "พื้นสว่าง" : "พื้นเข้ม") + "  กดค้าง " + s.holdMs() / 1000f + " วินาที", false);
        group(SOUND, "การโทรและเสียง", Voice.ready() ? (s.autoSpeaker() ? "เปิดลำโพงเอง" : "ไม่เปิดลำโพงเอง") + "  เสียงไทยพร้อม" : "ยังไม่มีเสียงไทย", !Voice.ready());
        group(SAFETY, "ฉุกเฉินและรหัส", s.real1669() ? "1669 โทรจริง" : "1669 ยังไม่โทรจริง", !s.real1669());
        group(REPORT, "รายงานปัญหา", "คัดลอกส่งให้ Claude ช่วยแก้", false);
        strong("เสร็จแล้ว กลับหน้าหลัก", this::finish);
    }

    /** What would keep the phone from doing its work, in a few words each. */
    static List<String> problems(android.content.Context c) {
        List<String> b = new ArrayList<>();
        RoleManager m = c.getSystemService(RoleManager.class);
        if (!m.isRoleHeld(RoleManager.ROLE_DIALER)) b.add("ยังไม่เป็นแอปโทรศัพท์หลัก");
        if (!m.isRoleHeld(RoleManager.ROLE_HOME)) b.add("ยังไม่เป็นหน้าหลัก");
        if (!Dialer.sim(c, true)) b.add("ซิมไม่พร้อม");
        if (Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0) b.add("เปิดโหมดเครื่องบินอยู่");
        if (c.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) b.add("ยังไม่ได้สิทธิ์โทรออก");
        if (!Reminders.exact(c)) b.add("ยังไม่ได้สิทธิ์เตือนยาตรงเวลา");
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) b.add("ยังไม่ได้สิทธิ์แจ้งเตือน");
        if (!NetLink.links(c).isEmpty() && (!NetLink.mic(c) || !c.getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName()))) b.add("โทรผ่านเน็ตยังไม่ได้สิทธิ์ครบ");
        android.media.AudioManager a = c.getSystemService(android.media.AudioManager.class);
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
        if (!NetLink.links(this).isEmpty()) {
            if (!NetLink.mic(this)) strong("อนุญาตไมโครโฟน สำหรับโทรผ่านเน็ต", () -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 3));
            if (!getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) strong("ให้รับสายผ่านเน็ตได้ตอนจอดับ", this::unrestricted);
        }
        button("เปิดการตั้งค่า Android", () -> leave(new Intent(Settings.ACTION_SETTINGS), 0));
        button("เปลี่ยนหน้าหลักหรือแอปโทรศัพท์กลับเป็นของเดิม", () -> leave(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), 0));
        text("ตรวจเครื่อง", 20, true);
        text(diagnostics(), 16, false);
    }

    @SuppressWarnings("BatteryLife") // calls must ring while the phone sleeps
    private void unrestricted() { leave(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())), 0); }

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
        int[] sky = {R.drawable.ic_morning, R.drawable.ic_noon, R.drawable.ic_evening, R.drawable.ic_night, R.drawable.ic_drop};
        String[] when = {"เช้า", "กลางวัน", "เย็น", "ก่อนนอน", "หยอดตา"};
        for (int i = 0; i < Reminders.COUNT; i++) {
            int k = i, g = i < 6 ? i / 2 : i - 3;
            if (i >= 6 || i % 2 == 0) title(when[g], sky[g], g == 3 ? 0xFF475569 : 0, 18); // the pale moon needs a darker tint on white
            boolean unsure = Reminders.on(this, i) && Reminders.day(this, i) == Reminders.today() && Reminders.state(this, i) == Reminders.UNSURE;
            line(Reminders.NAME[i], i < 6 ? i % 2 == 0 ? "ก่อนอาหาร" : "หลังอาหาร" : when[g], Reminders.status(this, i), unsure, MEDS, 0, () -> go(MEDS, k));
        }
        text("", 8, false);
        if (Reminders.oldOnes(this)) strong("ตั้งเวลายาครบทุกช่วงแล้ว", () -> { Reminders.allSet(this); page(); });
        button("ดูประวัติการกดยืนยัน", () -> go(MEDS, HISTORY));
    }

    private void history() {
        head("ประวัติเตือนยา");
        text("บอกได้แค่ว่ากดยืนยันหรือไม่ ไม่ได้ยืนยันว่ากินยาจริง ให้ดูกล่องยาประกอบ", 16, false);
        List<String> l = Reminders.history(this);
        if (l.isEmpty()) text("ยังไม่มีประวัติ", 17, false);
        for (String x : l) text(x, 17, false);
    }

    private boolean saveMed(int i, boolean on, int minute, String own) {
        boolean ok = Reminders.save(this, i, on, minute, own);
        if (!ok) toast("บันทึกไม่สำเร็จ พื้นที่เครื่องอาจเต็ม การเตือนอาจหายเมื่อปิดเครื่อง");
        return ok;
    }

    private void medicine(int i) {
        head(Reminders.NAME[i]);
        int at = Reminders.minute(this, i);
        EditText[] own = new EditText[1];
        check("เปิดเตือนช่วงนี้", Reminders.on(this, i), v -> { saveMed(i, v, Reminders.minute(this, i), own[0].getText().toString()); page(); });
        text(Reminders.status(this, i), 16, false);
        button("เวลา " + Reminders.clock(at) + " น. (แตะเพื่อเปลี่ยน)", () -> new TimePickerDialog(this, (x, h, m) -> {
            saveMed(i, Reminders.on(this, i), h * 60 + m, own[0].getText().toString());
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
            careful("ลบรูปยา", () -> { s.medPhoto(i).delete(); page(); });
        }
        button(b == null ? "เลือกรูปยา" : "เปลี่ยนรูปยา", () -> leave(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PILLS + i));

        text("เสียงเตือน", 20, true);
        own[0] = field("ข้อความที่ให้พูด (เว้นว่างไว้ก็ได้)", Reminders.own(this, i), InputType.TYPE_CLASS_TEXT);
        text("ถ้าเว้นว่าง จะพูดว่า " + (Reminders.own(this, i).isEmpty() ? Reminders.text(this, i) : "ข้อความมาตรฐานของช่วงนี้"), 16, false);
        strong("บันทึกข้อความ", () -> { if (saveMed(i, Reminders.on(this, i), Reminders.minute(this, i), own[0].getText().toString())) toast("บันทึกแล้ว"); });
        button(s.voiceFile(i).exists() ? "เปลี่ยนไฟล์เสียงที่อัดไว้" : "ใช้เสียงที่อัดไว้แทน", () -> leave(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), VOICE + i));
        if (s.voiceFile(i).exists()) careful("ลบไฟล์เสียง", () -> { s.voiceFile(i).delete(); page(); });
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
        check("เบอร์ไม่รู้จัก ไม่ให้ดัง แล้วแจ้งผู้ดูแลแทน (ตอนเน็ตหลุดจะดังตามปกติ)", s.onlyKnown(), v -> { s.p.edit().putBoolean("onlyKnown", v).apply(); });
        if (s.onlyKnown() && Trouble.to(this) < 0) text("ยังไม่ได้เชื่อมกับเครื่องผู้ดูแล จึงยังดังทุกเบอร์", 15, false);
        text("เบอร์อื่นที่ให้ดังได้ เช่น โรงพยาบาล ใส่บรรทัดละ 1 เบอร์: ชื่อ แล้วตามด้วยเบอร์", 15, false);
        EditText other = field("โรงพยาบาล 045000000", s.p.getString("okNumbers", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        button("บันทึกเบอร์เหล่านี้", () -> {
            for (String line : other.getText().toString().split("\n")) {
                java.util.regex.Matcher m = Store.OTHER.matcher(line);
                if (!line.trim().isEmpty() && (!m.find() || PhoneNum.normalize(m.group()).length() < 3 || m.find())) { toast("บรรทัดนี้ยังไม่ถูก: " + line.trim()); return; }
            }
            s.p.edit().putString("okNumbers", other.getText().toString().trim()).apply();
            toast("บันทึกแล้ว");
        });
        if (!Voice.sure()) {
            text("เครื่องนี้ยังไม่มีเสียงพูดภาษาไทย ต่อ Wi-Fi แล้วกดปุ่มนี้ เลือกภาษาไทยเพื่อดาวน์โหลด", 16, false);
            strong("ติดตั้งเสียงพูดภาษาไทย", () -> leave(new Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA), 0));
        }
        button("ลองฟังเสียงพูด", () -> Voice.check(() -> {
            Voice.hint("ทดสอบเสียงพูดภาษาไทย");
            toast(Voice.sure() ? "กำลังพูด ถ้าไม่ได้ยิน ให้เพิ่มเสียงที่ปุ่มข้างเครื่อง" : Voice.ready() ? "กำลังลองพูด ถ้าได้ยินแต่เสียงติ๊ง แปลว่ายังพูดไทยไม่ได้" : "เครื่องนี้ยังไม่มีเสียงภาษาไทย");
        }));
        text("สถานะเสียง: " + Voice.state(), 13, false);
    }

    private void safety() {
        head("ฉุกเฉินและรหัส");
        text(s.real1669() ? "ปุ่ม 1669 ตอนนี้: โทรจริง" : "ปุ่ม 1669 ตอนนี้: โหมดทดสอบ กดแล้วไม่โทรจริง", 17, false);
        careful(s.real1669() ? "เปลี่ยนเป็นโหมดทดสอบ" : "เปิดให้โทร 1669 จริง", this::switch1669);
        button("เปลี่ยนรหัสผู้ดูแล", this::changePin);
    }

    private void report() {
        head("รายงานปัญหา");
        text("ติ๊กอาการที่เจอ แล้วกดสร้างรายงาน เพื่อคัดลอกไปวางในแชตกับ Claude", 16, false);
        List<CheckBox> ticks = new ArrayList<>();
        for (String x : Report.SIGNS) ticks.add(check(x, false, null));
        EditText own = field("เล่าเพิ่ม เช่น เกิดตอนกี่โมง กดอะไรอยู่", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text("อย่าพิมพ์ชื่อ เบอร์ ชื่อยา หรือรหัส", 15, false);
        Runnable make = () -> {
            if (working) return;
            working = true;
            StringBuilder b = new StringBuilder();
            for (CheckBox x : ticks) if (x.isChecked()) b.append("- ").append(x.getText()).append('\n');
            String signs = b.toString(), more = own.getText().toString();
            IO.execute(() -> {
                String t = Report.text(getApplicationContext(), signs, more);
                runOnUiThread(() -> {
                    working = false;
                    if (isFinishing() || isDestroyed() || part != REPORT) return;
                    reportText(t);
                });
            });
        };
        strong("สร้างรายงาน", make);
    }

    /** The second step: what will be copied is on the screen before it can be copied. */
    private void reportText(String t) {
        start(false);
        Button back = button("‹  กลับ", this::page);
        back.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(48)));
        title("ตรวจแล้วคัดลอก", ICON[REPORT], HUE[REPORT], 24);
        text("แอปไม่ได้ใส่ชื่อ เบอร์ รูป ข้อความเตือนยา หรือรหัส แต่มีเวลาเตือนยา อ่านดูว่าส่วนที่พิมพ์เองไม่มีข้อมูลส่วนตัว แอปไม่ส่งข้อมูลไปไหนเอง", 15, false);
        strong("คัดลอกรายงาน", () -> {
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Senior Phone", t));
            toast("คัดลอกแล้ว นำไปวางในแชตกับ Claude ได้เลย");
        });
        button("ส่งไปเครื่องอื่น (LINE หรือแอปอื่น)", () -> leave(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "ส่งรายงาน"), 0));
        text(t, 13, false).setTextIsSelectable(true);
    }

    private void role(String r, String label) {
        RoleManager m = getSystemService(RoleManager.class);
        if (!m.isRoleAvailable(r)) { text(label + ": เครื่องนี้ไม่รองรับ", 17, false); return; }
        if (m.isRoleHeld(r)) { text(label + ": ตั้งแล้ว", 17, false); return; }
        strong("ตั้งเป็น" + label, () -> leave(m.createRequestRoleIntent(r), ROLE));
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
        strong("บันทึก", () -> save.accept(true));

        title("โทรผ่านเน็ต", R.drawable.ic_phone, HUE[FAMILY], 20);
        boolean on2 = NetLink.linked(this, i);
        text(on2 ? "เชื่อมแล้ว โทรผ่านเน็ตก่อน ถ้าไม่ติดจะโทรผ่านซิมเอง  " + (NetLink.online() ? "ตอนนี้ต่อเน็ตอยู่" : "ตอนนี้ยังไม่ต่อเน็ต") : "ให้คนนี้ลงแอปครอบครัวในมือถือ Android แล้วส่งรหัสเชื่อมให้ รหัสเหมือนกุญแจ อย่าส่งให้คนอื่น", 16, false);
        if (on2) check("ส่งแจ้งปัญหาของเครื่องนี้ไปที่คนนี้ (เลือกได้คนเดียว)", Trouble.to(this) == i, yes -> { if (yes) s.p.edit().putInt("main", i).apply(); page(); });
        EditText own = field("เบอร์ของเครื่องนี้ ใส่ไปกับรหัส เพื่อให้โทรผ่านซิมแทนได้", s.p.getString("ownNumber", ""), InputType.TYPE_CLASS_PHONE);
        EditText alias = field("ชื่อที่ใช้ในข้อความแจ้งปัญหา (เว้นว่าง = ใช้ชื่อเดิม)", s.p.getString("alias" + i, ""), InputType.TYPE_CLASS_TEXT);
        button("บันทึกชื่อนี้", () -> { s.p.edit().putString("alias" + i, alias.getText().toString().trim()).apply(); toast("บันทึกแล้ว"); });
        if (!p.callable()) text("บันทึกชื่อและเบอร์ก่อน", 16, false);
        else button(on2 ? "ส่งรหัสเชื่อมอีกครั้ง" : "สร้างและส่งรหัสเชื่อม", () -> {
            if (!NetLink.mic(this)) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 3); return; }
            String mine = PhoneNum.normalize(own.getText().toString());
            if (!PhoneNum.validPersonal(mine)) { toast("ใส่เบอร์ของเครื่องนี้ก่อน"); return; }
            s.p.edit().putString("ownNumber", mine).apply();
            String code = NetLink.code(this, i);
            if (code == null) { toast("บันทึกไม่สำเร็จ พื้นที่เครื่องอาจเต็ม"); return; }
            leave(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "รหัสเชื่อมแอปโทรหาพ่อ คัดลอกข้อความนี้ทั้งหมด แล้วเปิดแอปกดวางรหัส\n" + code + "\nเบอร์ " + mine), "ส่งรหัสเชื่อม"), 0);
        });
        if (on2) careful("ยกเลิกการเชื่อม", () -> { NetLink.unlink(this, i); page(); });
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

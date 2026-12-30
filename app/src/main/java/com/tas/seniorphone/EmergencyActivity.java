package com.tas.seniorphone;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Second step of 1669. A repeated tap on the home button can not pass through. */
public class EmergencyActivity extends Activity {
    private long shown;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        Ui u = new Ui(this);
        boolean real = Store.get(this).real1669();
        LinearLayout root = u.col();
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(u.dp(28), u.dp(90), u.dp(28), 0);
        LinearLayout go = u.button(R.drawable.ic_ambulance, "โทร 1669", real ? null : "โหมดทดสอบ", u.hot, u.hotInk, 36);
        LinearLayout back = u.button(0, "กลับ", null, u.card, u.ink, 28);
        TextView note = u.text("", 26, u.ink);
        root.addView(go, u.lp(-1, u.dp(150), 0, 0));
        root.addView(back, u.lp(u.dp(220), u.dp(84), 0, 36));
        root.addView(note, u.lp(-1, -2, 0, 30));
        go.setOnClickListener(v -> {
            if (SystemClock.elapsedRealtime() - shown < 700) return;
            Ui.buzz(this, 150);
            if (!Store.get(this).real1669()) {
                note.setText("โหมดทดสอบ\nไม่ได้โทร 1669 จริง");
                Voice.hint("โหมดทดสอบ ไม่ได้โทรจริง");
            } else if (Dialer.emergency(this)) finish();
            else if (!Dialer.systemDialer(this, Dialer.EMERGENCY)) note.setText("โทรไม่ได้\nขอให้คนใกล้ตัวช่วยโทร 1669");
        });
        back.setOnClickListener(v -> finish());
        Ui.setRoot(this, root, u.bg);
        Voice.hint("กดปุ่มใหญ่ เพื่อโทรขอความช่วยเหลือฉุกเฉิน");
    }

    @Override protected void onResume() { super.onResume(); shown = SystemClock.elapsedRealtime(); }
    @Override protected void onStop() { super.onStop(); finish(); }
}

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
        root.setPadding(u.dp(28), u.dp(40), u.dp(28), 0);
        LinearLayout back = u.picture("กลับ", u.card, u.ink, R.drawable.ic_cross, 76);
        TextView note = u.text("", 20, u.ink);
        LinearLayout go = u.ambulance("โทร 1669", real, 170, 50, true, () -> call(note));
        root.addView(go, u.lp(-1, u.dp(330), 0, 0));
        root.addView(back, u.lp(u.dp(240), u.dp(140), 0, 40));
        root.addView(note, u.lp(-1, -2, 0, 14));
        back.setOnClickListener(v -> finish());
        Ui.setRoot(this, root, u.bg);
        Voice.hint("กดค้างที่รูปรถพยาบาลอีกครั้ง เพื่อเรียกคนมาช่วย ถ้าไม่โทร กดกากบาท");
    }

    private void call(TextView note) {
        if (SystemClock.elapsedRealtime() - shown < 700) return;
        if (!Store.get(this).real1669()) {
            note.setText("โหมดทดสอบ\nไม่ได้โทร 1669 จริง");
            Voice.hint("โหมดทดสอบ ไม่ได้โทรจริง");
        } else if (Dialer.emergency(this)) finish();
        else if (!Dialer.systemDialer(this, Dialer.EMERGENCY)) note.setText("โทรไม่ได้\nขอให้คนใกล้ตัวช่วยโทร 1669");
    }

    @Override protected void onResume() { super.onResume(); shown = SystemClock.elapsedRealtime(); }
    @Override protected void onStop() { super.onStop(); finish(); }
}

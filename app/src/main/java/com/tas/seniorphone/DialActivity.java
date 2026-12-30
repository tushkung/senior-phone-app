package com.tas.seniorphone;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Android requires a default phone app to have a working dial pad. The elder never needs it. */
public class DialActivity extends Activity {
    private TextView out;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        out = new TextView(this);
        out.setTextSize(34);
        out.setTextColor(0xFF171717);
        out.setGravity(Gravity.CENTER);
        r.addView(out, new LinearLayout.LayoutParams(-1, 220));
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        int w = getResources().getDisplayMetrics().widthPixels / 3 - 20;
        for (String k : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"}) {
            Button x = new Button(this);
            x.setText(k);
            x.setTextSize(30);
            x.setOnClickListener(v -> { if (out.length() < 20) out.append(k); });
            g.addView(x, w, w * 2 / 3);
        }
        r.addView(g);
        Button call = new Button(this), del = new Button(this);
        call.setText("โทร");
        call.setTextSize(28);
        del.setText("ลบ");
        del.setTextSize(22);
        r.addView(call, new LinearLayout.LayoutParams(-1, w * 2 / 3));
        r.addView(del, new LinearLayout.LayoutParams(-1, w / 2));
        del.setOnClickListener(v -> { if (out.length() > 0) out.setText(out.getText().subSequence(0, out.length() - 1)); });
        call.setOnClickListener(v -> {
            if (out.length() > 0 && !Dialer.call(this, out.getText().toString())) Toast.makeText(this, "โทรไม่ได้ ตรวจสิทธิ์โทรศัพท์", Toast.LENGTH_LONG).show();
        });
        Ui.setRoot(this, r, 0xFFFFFFFF);
        fill(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); fill(i); }

    /** Only fills the number in. A person must press call. */
    private void fill(Intent i) {
        Uri d = i == null ? null : i.getData();
        String s = d == null || !"tel".equals(d.getScheme()) || d.getSchemeSpecificPart() == null ? "" : d.getSchemeSpecificPart();
        s = s.split("[,;pPwW]", 2)[0].replaceAll("[ ().-]", ""); // drop pauses and what follows, never join them to the number
        out.setText(s.matches("[0-9+*#]*") ? s : "");
    }
}

package com.tas.seniorfamily;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers to build pages. */
final class Kit {
    static final int INK = 0xFF18212B, SOFT = 0xFF4B5966, GREEN = 0xFF14532D, RED = 0xFFA32626, NIGHT = 0xFF14202B, PAPER = 0xFFF4F6F8, WHITE = 0xFFFFFFFF;
    final Activity a;
    Kit(Activity a) { this.a = a; }

    int dp(float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    LinearLayout col(int bg) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(bg);
        return l;
    }

    TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    RippleDrawable plate(int fill, int edge, float round) {
        GradientDrawable g = new GradientDrawable(), mask = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(round));
        if (edge != 0) g.setStroke(dp(2), edge);
        mask.setColor(WHITE);
        mask.setCornerRadius(dp(round));
        return new RippleDrawable(ColorStateList.valueOf(0x33888888), g, mask);
    }

    ImageView icon(int id, int tint) {
        ImageView v = new ImageView(a);
        v.setImageResource(id);
        v.setColorFilter(tint);
        return v;
    }

    ImageView face(int size) {
        ImageView v = new ImageView(a);
        android.graphics.Bitmap b = BitmapFactory.decodeFile(App.me.face().getPath());
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFD9D2C2);
        g.setCornerRadius(dp(20));
        v.setBackground(g);
        v.setClipToOutline(true);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (b != null) v.setImageBitmap(b); else { v.setImageResource(R.drawable.ic_person); v.setColorFilter(0xFF5A6B7A); }
        v.setContentDescription("รูป" + App.me.dad());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    /** A wide button. hold: must be pressed for a second. */
    LinearLayout button(String s, int icon, int fill, int ink, int edge, int size, boolean hold, Runnable r) {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setMinimumHeight(dp(56));
        b.setBackground(plate(fill, edge, 16));
        if (icon != 0) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(size + 8), dp(size + 8)); p.rightMargin = dp(12); b.addView(icon(icon, ink), p); }
        TextView t = text(s, size, ink, true);
        t.setGravity(Gravity.CENTER);
        b.addView(t);
        b.setContentDescription(s);
        press(b, hold, r);
        return b;
    }

    @SuppressLint("ClickableViewAccessibility")
    void press(View b, boolean hold, Runnable r) {
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> r.run()); // with hold, only a screen reader arrives here
        if (!hold) return;
        Handler h = new Handler(Looper.getMainLooper());
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: v.setPressed(true); v.setAlpha(.6f); h.postDelayed(() -> { v.setAlpha(1); v.setPressed(false); r.run(); }, 1000); break;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: case MotionEvent.ACTION_POINTER_DOWN: v.setPressed(false); v.setAlpha(1); h.removeCallbacksAndMessages(null); break;
                default:
            }
            return true;
        });
    }

    LinearLayout.LayoutParams wide(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    void show(View v, int bg) {
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(bg);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        f.setOnApplyWindowInsetsListener((x, in) -> { x.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom()); return in; });
        a.setContentView(f);
        a.getWindow().setStatusBarColor(bg);
        a.getWindow().setNavigationBarColor(bg);
        a.getWindow().getDecorView().setSystemUiVisibility(bg == NIGHT ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        f.requestApplyInsets();
    }

    /** Through the SIM. Without the permission the phone app opens with the number filled in. */
    void sim() {
        String n = App.me.number();
        if (n.isEmpty()) { android.widget.Toast.makeText(a, "ใส่เบอร์ในหน้าตั้งค่าก่อน", android.widget.Toast.LENGTH_LONG).show(); return; }
        boolean may = a.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        try { a.startActivity(new android.content.Intent(may ? android.content.Intent.ACTION_CALL : android.content.Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", n, null))); }
        catch (RuntimeException e) { android.widget.Toast.makeText(a, "เครื่องนี้โทรผ่านซิมไม่ได้", android.widget.Toast.LENGTH_LONG).show(); }
    }
}

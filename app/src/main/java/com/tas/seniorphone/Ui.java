package com.tas.seniorphone;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours and big buttons for the elder's screens. */
final class Ui {
    final Context c;
    final boolean light;
    final int bg, ink, card, line, hot, hotInk;
    static final int GREEN = 0xFF14532D, PALE = 0xFFF2F2EE, RED = 0xFF801E1E;

    Ui(Context c) {
        this.c = c;
        light = Store.get(c).lightTheme();
        bg = light ? 0xFFF3F3F0 : 0xFF101010;
        ink = light ? 0xFF171717 : Color.WHITE;
        card = light ? 0xFFE8E8E4 : 0xFF202020;
        line = light ? 0xFF444444 : 0xFFD0D0D0;
        hot = light ? RED : PALE;
        hotInk = light ? Color.WHITE : 0xFF8A1C1C;
    }

    int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    GradientDrawable box(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(16));
        g.setStroke(dp(3), line);
        return g;
    }

    TextView text(String s, float dpSize, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        // Sized in dp on purpose: every button must stay on one screen whatever the font setting.
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, dpSize);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    ImageView icon(int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(color);
        return v;
    }

    /** As large a square as fits. Photos are square, so the whole face always shows. */
    @SuppressLint({"ViewConstructor", "AppCompatCustomView"})
    private static final class Square extends ImageView {
        Square(Context c) { super(c); }
        @Override protected void onMeasure(int w, int h) {
            int side = Math.min(MeasureSpec.getSize(w), MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(h));
            setMeasuredDimension(side, side);
        }
    }

    ImageView face(int person) {
        ImageView v = new Square(c);
        Bitmap b = person < 0 ? null : Store.get(c).photo(person);
        GradientDrawable r = new GradientDrawable();
        r.setColor(0xFFD0D0D0);
        r.setCornerRadius(dp(12));
        v.setBackground(r);
        v.setClipToOutline(true);
        if (b != null) { v.setImageBitmap(b); v.setScaleType(ImageView.ScaleType.CENTER_CROP); }
        else { v.setImageResource(R.drawable.ic_person); v.setColorFilter(0xFF2C2C2C); }
        return v;
    }

    /** One line that shrinks until the whole name fits: half a name could be read as somebody else. */
    TextView name(String s, float dpSize, int color, int maxWidth) {
        TextView t = text(s, dpSize, color);
        for (float z = dpSize; z > 18 && t.getPaint().measureText(s) > maxWidth; z -= 1) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, z - 1);
        t.setMaxLines(1);
        return t;
    }

    /** Goes to another page. Dashed and without a face, so it does not look like a call button. */
    LinearLayout step(String label, boolean back, float size) {
        LinearLayout b = row();
        GradientDrawable g = box(bg);
        g.setStroke(dp(3), line, dp(10), dp(7));
        b.setBackground(g);
        b.setGravity(Gravity.CENTER);
        ImageView arrow = icon(R.drawable.ic_next, ink);
        if (back) arrow.setRotation(180);
        TextView t = text(label, size, ink);
        t.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(dp(32), dp(32));
        if (back) b.addView(arrow, a);
        b.addView(t);
        if (!back) b.addView(arrow, a);
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        return b;
    }

    /** Icon + label button. */
    LinearLayout button(int icon, String label, String small, int fill, int color, float size) {
        LinearLayout b = row();
        b.setBackground(box(fill));
        b.setGravity(Gravity.CENTER);
        if (icon != 0) b.addView(icon(icon, color), new LinearLayout.LayoutParams(dp(size * 1.5f), dp(size * 1.5f)));
        LinearLayout t = col();
        t.setPadding(dp(14), 0, dp(4), 0);
        t.addView(text(label, size, color));
        if (small != null) t.addView(text(small, 17, color));
        b.addView(t);
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(small == null ? label : label + " " + small);
        return b;
    }

    LinearLayout row() { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    LinearLayout col() { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }

    LinearLayout.LayoutParams lp(int w, int h, float weight, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.topMargin = dp(top);
        return p;
    }

    /** Full screen root with system bar insets handled. */
    static void setRoot(Activity a, View v, int bg) {
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(bg);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        f.setOnApplyWindowInsetsListener((x, in) -> {
            x.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in;
        });
        a.setContentView(f);
        a.getWindow().setStatusBarColor(bg);
        a.getWindow().setNavigationBarColor(bg);
        boolean lightBg = Color.luminance(bg) > 0.5f;
        a.getWindow().getDecorView().setSystemUiVisibility(lightBg ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
        f.requestApplyInsets();
    }

    static void buzz(Context c, int ms) {
        Vibrator v = c.getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }
}

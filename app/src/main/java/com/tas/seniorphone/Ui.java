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

    /** color 0 keeps the colours of the drawing. */
    ImageView icon(int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        if (color != 0) v.setColorFilter(color);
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
        else { v.setImageResource(person == -2 ? R.drawable.ic_question : person == -3 ? R.drawable.ic_ambulance : R.drawable.ic_person); v.setColorFilter(0xFF2C2C2C); }
        return v;
    }

    /** One line that shrinks until the whole name fits: half a name could be read as somebody else. */
    TextView name(String s, float dpSize, int color, int maxWidth) {
        TextView t = text(s, dpSize, color);
        for (float z = dpSize; z > 18 && t.getPaint().measureText(s) > maxWidth; z -= 1) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, z - 1);
        t.setMaxLines(1);
        return t;
    }

    /** A button that is understood without reading. The label is only for TalkBack and the tests. */
    LinearLayout picture(String label, int fill, int color, int... iconAndSize) {
        LinearLayout b = row();
        b.setBackground(box(fill));
        b.setGravity(Gravity.CENTER);
        for (int i = 0; i < iconAndSize.length; i += 2) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(iconAndSize[i + 1]), dp(iconAndSize[i + 1]));
            if (i > 0) p.leftMargin = dp(20);
            b.addView(icon(iconAndSize[i], color), p);
        }
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        return b;
    }

    /** Words, for the caregiver only. */
    LinearLayout worded(String label, int fill, int color, float size) {
        LinearLayout b = picture(label, fill, color);
        b.addView(text(label, size, color));
        return b;
    }

    /** End or refuse a call: the handset lies down on dark red. */
    LinearLayout hangUp(String label) {
        LinearLayout b = picture(label, RED, Color.WHITE, R.drawable.ic_phone, 72);
        b.getChildAt(0).setRotation(135);
        return b;
    }

    /** Goes to another page. Dashed and without a face, so it does not look like a call button. */
    LinearLayout step(String label, boolean back) {
        LinearLayout b = back ? picture(label, bg, ink, R.drawable.ic_next, 34, R.drawable.ic_home, 54) : picture(label, bg, ink, R.drawable.ic_people, 110, R.drawable.ic_next, 38);
        if (back) b.getChildAt(0).setRotation(180);
        else if (!light) ((ImageView) b.getChildAt(0)).clearColorFilter();
        GradientDrawable g = box(bg);
        g.setStroke(dp(3), line, dp(10), dp(7));
        b.setBackground(g);
        return b;
    }

    /** Ambulance and number, press and hold. The small line only shows while the button is in test mode, for the caregiver. */
    LinearLayout ambulance(String label, boolean real, int iconSize, float size, boolean tall, Runnable done) {
        PersonButton b = new PersonButton(c, Math.min(1000, Store.get(c).holdMs()), done, () -> Voice.hint("กดค้างไว้ เพื่อเรียกรถพยาบาล")); // never longer than a second
        b.progress(0xFFE3A3A3);
        b.setBackground(box(hot));
        b.setClipToOutline(true);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription((real ? label : label + " โหมดทดสอบ") + " กดค้าง");
        b.addView(icon(R.drawable.ic_ambulance, hotInk), new LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)));
        LinearLayout t = col();
        if (tall) b.setOrientation(LinearLayout.VERTICAL); else t.setPadding(dp(16), 0, 0, 0);
        t.addView(text("1669", size, hotInk));
        if (!real) t.addView(text("โหมดทดสอบ", 16, hotInk));
        b.addView(t);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(dp(42), dp(42));
        if (tall) q.topMargin = dp(6); else q.leftMargin = dp(14);
        b.addView(icon(R.drawable.ic_press, hotInk), q);
        return b;
    }

    LinearLayout row() { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    LinearLayout col() { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }

    LinearLayout.LayoutParams lp(int w, int h, float weight, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.topMargin = dp(top);
        return p;
    }

    /**
     * Full screen root with system bar insets handled. On the elder's pages the bar of Android with its clock and small icons is hidden:
     * less to look at, and a stray swipe only shows it for a moment. The caregiver's pages keep it.
     */
    static void setRoot(Activity a, View v, int bg) {
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(bg);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        f.setOnApplyWindowInsetsListener((x, in) -> {
            x.setPadding(in.getSystemWindowInsetLeft(), Math.max(in.getSystemWindowInsetTop(), in.getDisplayCutout() == null ? 0 : in.getDisplayCutout().getSafeInsetTop()), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in;
        });
        a.setContentView(f);
        a.getWindow().setStatusBarColor(bg);
        a.getWindow().setNavigationBarColor(bg);
        boolean lightBg = Color.luminance(bg) > 0.5f;
        boolean elder = !(a instanceof CareActivity || a instanceof DialActivity);
        if (elder) { // our background also fills the strip beside the camera
            android.view.WindowManager.LayoutParams w = a.getWindow().getAttributes();
            w.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            a.getWindow().setAttributes(w);
        }
        a.getWindow().getDecorView().setSystemUiVisibility((lightBg ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0)
            | (elder ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0));
        f.requestApplyInsets();
    }

    /** Felt as strongly as an alarm: Android leaves out weaker kinds when a switch in its settings is off, when it saves battery, or from a service. */
    static final android.media.AudioAttributes FELT = new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM)
        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    /** Small motors need about a tenth of a second before a hand feels anything. */
    static void buzz(Context c, int ms) {
        Vibrator v = c.getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(Math.max(ms, 100), v.hasAmplitudeControl() ? 255 : VibrationEffect.DEFAULT_AMPLITUDE), FELT);
    }
}

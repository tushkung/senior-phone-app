package com.tas.seniorfamily;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import com.tas.seniornet.Calls;

/** Keeps the app listening, rings, and holds the sound settings of the phone during a call. */
public class LinkService extends Service {
    private static final AudioAttributes RING = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private Ringtone tune;
    private boolean talking;
    private AudioFocusRequest focus;

    /** Brings notification, ringing and sound in line with the call. */
    static void show(Context c) {
        try { c.startForegroundService(new Intent(c, LinkService.class)); }
        catch (RuntimeException e) { android.util.Log.w("SeniorNet", "service refused", e); } // from the background: opening the app starts it
    }

    /** His picture, round and small enough for a notification. Null when none was chosen. */
    static Bitmap face(int who) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 2;
        Bitmap b = BitmapFactory.decodeFile(App.me.face(who).getPath(), o);
        if (b == null) return null;
        int side = Math.min(b.getWidth(), b.getHeight()), size = 256;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setTranslate(-(b.getWidth() - side) / 2f, -(b.getHeight() - side) / 2f);
        m.postScale(size / (float) side, size / (float) side);
        s.setLocalMatrix(m);
        p.setShader(s);
        new Canvas(out).drawCircle(size / 2f, size / 2f, size / 2f, p);
        return out;
    }

    private static LinkService me;

    /** Android wants a line while the app listens. It stays off the lock screen, and tells the one who looks after the phones how his phone is. */
    private static Notification.Builder quiet(Context c) {
        App a = App.me;
        String title = "รอรับสายจาก" + a.dad(), text = "";
        long seen = a.p.getLong("seen", 0);
        int bat = a.p.getInt("battery", -1);
        boolean plug = a.p.getBoolean("charging", false);
        if (Trouble.main(a) && seen > 0) {
            text = "ติดต่อได้ล่าสุด " + Trouble.time(seen);
            if (a.p.getBoolean("lost", false)) { title = "ขาดการติดต่อกับเครื่อง" + a.dad(); text = "ล่าสุด " + Trouble.time(seen); }
            else if (bat >= 0 && bat <= 20 && !plug) { title = a.dad() + " แบตใกล้หมด"; text = "เหลือ " + bat + "% ยังไม่ได้ชาร์จ  " + text; }
            else if (bat >= 0) title = a.dad() + " แบต " + bat + "%" + (plug ? " กำลังชาร์จ" : "");
        }
        Notification.Builder b = new Notification.Builder(c, "link").setSmallIcon(R.drawable.ic_phone).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_SECRET).setContentTitle(title).setContentIntent(open(c, MainActivity.class, 1));
        if (!text.isEmpty()) b.setContentText(text);
        Bitmap face = face(App.DAD);
        return face == null ? b : b.setLargeIcon(face);
    }

    /** The words of the line changed. */
    static void words() {
        if (me != null && (Calls.get() == null || Calls.get().state() == Calls.State.IDLE)) me.getSystemService(NotificationManager.class).notify(1, quiet(me).build());
    }

    static void missed(Context c, int who) {
        c.getSystemService(NotificationManager.class).notify(3, new Notification.Builder(c, "missed").setSmallIcon(R.drawable.ic_phone).setContentTitle("ไม่ได้รับสายจาก" + App.me.name(who))
            .setContentText("แตะเพื่อโทรกลับ").setLargeIcon(face(who)).setAutoCancel(true).setContentIntent(open(c, MainActivity.class, 3)).build());
    }

    private static PendingIntent open(Context c, Class<?> page, int n) {
        return PendingIntent.getActivity(c, n, new Intent(c, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        me = this;
        Calls k = Calls.get();
        Calls.State s = k == null ? Calls.State.IDLE : k.state();
        boolean ringing = s == Calls.State.RINGING_HERE, busy = s != Calls.State.IDLE && !ringing;
        Notification.Builder b = s == Calls.State.IDLE ? quiet(this) : new Notification.Builder(this, ringing ? "incoming" : "link").setVisibility(Notification.VISIBILITY_PUBLIC).setSmallIcon(R.drawable.ic_phone).setOngoing(true)
            .setContentTitle(ringing ? App.me.name(k.peer()) + "โทรมา" : busy ? "กำลังคุยกับ" + App.me.name(k.peer()) : "")
            .setContentIntent(open(this, CallActivity.class, 2));
        if (ringing) {
            b.setCategory(Notification.CATEGORY_CALL).setFullScreenIntent(open(this, CallActivity.class, 2), true);
            PendingIntent no = PendingIntent.getBroadcast(this, 4, new Intent(this, Wake.class).setAction("no").setData(android.net.Uri.fromParts("call", k.id(), null)).putExtra("call", k.id()), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent yes = PendingIntent.getActivity(this, 5, new Intent(this, CallActivity.class).setAction("answer").setData(android.net.Uri.fromParts("call", k.id(), null)).putExtra("call", k.id()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Bitmap face = face(k.peer());
            if (face != null) b.setLargeIcon(face);
            if (Build.VERSION.SDK_INT >= 31) { // his face, a green and a red button, like any other call
                Person.Builder p = new Person.Builder().setName(App.me.name(k.peer())).setImportant(true);
                if (face != null) p.setIcon(Icon.createWithBitmap(face));
                b.setContentText("โทรผ่านเน็ต").setStyle(Notification.CallStyle.forIncomingCall(p.build(), no, yes));
            } else {
                b.addAction(new Notification.Action.Builder(null, "ไม่รับ", no).build());
                b.addAction(new Notification.Action.Builder(null, "รับสาย", yes).build());
            }
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, b.build(), busy && App.me.mic() ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE);
            else startForeground(1, b.build());
        } catch (RuntimeException e) { startForeground(1, b.build()); }
        if (s == Calls.State.IDLE && k != null && !k.linked(App.DAD) && !k.linked(App.SECOND)) { me = null; ring(false); sound(false); stopSelf(id); return START_NOT_STICKY; }
        nm.cancel(ringing ? 3 : -1);
        ring(ringing);
        sound(busy);
        return START_STICKY;
    }

    private void ring(boolean on) {
        if (on == (tune != null)) return;
        Vibrator v = getSystemService(Vibrator.class);
        if (!on) { tune.stop(); tune = null; if (v != null) v.cancel(); return; }
        tune = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
        if (tune == null) return;
        tune.setAudioAttributes(RING);
        if (Build.VERSION.SDK_INT >= 28) tune.setLooping(true);
        tune.play();
        if (v != null && getSystemService(AudioManager.class).getRingerMode() != AudioManager.RINGER_MODE_SILENT) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 800, 1200}, 0), RING);
    }

    private void sound(boolean on) {
        if (on == talking) return;
        talking = on;
        AudioManager a = getSystemService(AudioManager.class);
        if (on) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(f -> { if (Calls.get() != null) Calls.get().hold(f < 0); }).build(); // a SIM call was answered: silent until it is over
            a.requestAudioFocus(focus);
            a.setMode(AudioManager.MODE_IN_COMMUNICATION);
        } else {
            a.setSpeakerphoneOn(false);
            a.setMode(AudioManager.MODE_NORMAL);
            a.abandonAudioFocusRequest(focus);
        }
    }

    @Override public void onDestroy() { me = null; ring(false); sound(false); super.onDestroy(); }
}

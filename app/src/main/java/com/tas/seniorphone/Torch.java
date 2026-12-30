package com.tas.seniorphone;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

final class Torch {
    private Torch() {}
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static String id;
    private static boolean on, registered;
    private static Runnable ui;
    private static Runnable off;

    static boolean on() { return on; }

    static void listen(Context c, Runnable r) {
        ui = r;
        if (r != null && find(c) && !registered) {
            registered = true;
            manager(c).registerTorchCallback(new CameraManager.TorchCallback() {
                @Override public void onTorchModeChanged(String i, boolean e) {
                    if (!i.equals(id)) return;
                    on = e;
                    H.removeCallbacks(off);
                    if (e) H.postDelayed(off, 600_000); // forgotten torch: off after 10 minutes
                    if (ui != null) ui.run();
                }
                @Override public void onTorchModeUnavailable(String i) {
                    if (!i.equals(id)) return;
                    on = false;
                    H.removeCallbacks(off);
                    if (ui != null) ui.run();
                }
            }, H);
        }
        if (r != null) r.run();
    }

    private static CameraManager manager(Context c) { return c.getApplicationContext().getSystemService(CameraManager.class); }

    private static boolean find(Context c) {
        if (id != null) return true;
        final Context app = c.getApplicationContext();
        off = () -> set(app, false);
        try {
            for (String s : manager(c).getCameraIdList()) {
                CameraCharacteristics k = manager(c).getCameraCharacteristics(s);
                Integer face = k.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(k.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)) && face != null && face == CameraCharacteristics.LENS_FACING_BACK) { id = s; return true; }
            }
        } catch (CameraAccessException | RuntimeException e) { /* no torch */ }
        return false;
    }

    static boolean toggle(Context c) { return find(c) && set(c, !on); }

    private static boolean set(Context c, boolean v) {
        try { manager(c).setTorchMode(id, v); return true; }
        catch (CameraAccessException | RuntimeException e) { return false; }
    }
}

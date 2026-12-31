package com.tas.seniorphone;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.telecom.TelecomManager;

final class Dialer {
    private Dialer() {}
    static final String EMERGENCY = "1669";
    private static long pendingUntil;

    /** Telecom has reported the call, so CallHub.busy() takes over from here. */
    static void added(android.telecom.Call c) {
        if (c.getDetails() != null && c.getDetails().getCallDirection() == android.telecom.Call.Details.DIRECTION_OUTGOING) pendingUntil = 0;
    }

    static boolean isDefault(Context c) {
        RoleManager r = c.getSystemService(RoleManager.class);
        return r != null && r.isRoleAvailable(RoleManager.ROLE_DIALER) && r.isRoleHeld(RoleManager.ROLE_DIALER);
    }

    /** At least one SIM is in the phone; ready: and it works, without a PIN to type for example. */
    static boolean sim(Context c, boolean ready) {
        android.telephony.TelephonyManager t = c.getSystemService(android.telephony.TelephonyManager.class);
        for (int k = 0; k < Math.max(1, t.getPhoneCount()); k++) if (ready ? t.getSimState(k) == android.telephony.TelephonyManager.SIM_STATE_READY : t.getSimState(k) != android.telephony.TelephonyManager.SIM_STATE_ABSENT) return true;
        return false;
    }

    /**
     * Why a call to the family can not work now, in words to say; null when it can. Not asked for 1669:
     * some networks take emergency calls without a SIM, so that button always tries.
     */
    static String blocked(Context c) {
        if (CallHub.busy()) return null;
        boolean sim = sim(c, false);
        String why = !sim || App.debug && Store.get(c).p.getBoolean("pretendNoSim", false) ? "ยังไม่ได้ใส่ซิม โทรไม่ได้"
            : android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) != 0 ? "เปิดโหมดเครื่องบินอยู่ โทรไม่ได้" : null;
        if (why != null) Diary.add("dial stopped: " + (sim ? "airplane mode or test" : "no sim"));
        return why;
    }

    /** One request per tap: ignored while Telecom is still starting the last one, or while a call exists. */
    static boolean call(Activity a, String number) {
        if (CallHub.busy()) {
            a.startActivity(new Intent(a, InCallActivity.class));
            return true;
        }
        if (SystemClock.elapsedRealtime() < pendingUntil) return true;
        return place(a, number);
    }

    /** Never held back by the guards for normal calls. */
    static boolean emergency(Activity a) {
        if (!Store.get(a).real1669()) return false;
        Store.get(a).helpCalled();
        return place(a, EMERGENCY);
    }

    /** Fallback: the phone app that came with the device, never this app again. */
    static boolean systemDialer(Activity a, String number) {
        String pkg = a.getSystemService(TelecomManager.class).getSystemDialerPackage();
        if (pkg == null || pkg.equals(a.getPackageName())) return false;
        if (EMERGENCY.equals(number)) Store.get(a).helpCalled();
        try {
            a.startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).setPackage(pkg));
            return true;
        } catch (RuntimeException e) { return false; }
    }

    static boolean place(Context a, String number) {
        if (a.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) { Diary.add("dial: no permission"); return false; }
        try {
            Bundle x = new Bundle();
            if (Store.get(a).autoSpeaker()) x.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true);
            pendingUntil = SystemClock.elapsedRealtime() + 10_000;
            a.getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel", number, null), x);
            Diary.add("dial asked");
            return true;
        } catch (RuntimeException e) { pendingUntil = 0; Diary.add("dial failed " + e.getClass().getSimpleName()); return false; }
    }
}

package com.tas.seniorphone;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import com.tas.seniornet.Calls;

/** Keeps this app alive so that internet calls can ring, and keeps the microphone during one. The work is done in NetLink. */
public class LinkService extends Service {
    static void show(Context c) {
        try { c.startForegroundService(new Intent(c, LinkService.class)); }
        catch (RuntimeException e) { Diary.add("link service refused " + e.getClass().getSimpleName()); } // from the background: the next visit of the home page starts it
    }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int flags, int id) {
        boolean talk = Calls.get() != null && Calls.get().state() == Calls.State.TALKING;
        Notification n = new Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_phone).setContentTitle("รอรับสายผ่านเน็ต").setOngoing(true).build();
        int quiet = Build.VERSION.SDK_INT >= 30 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE : ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST;
        try { startForeground(11, n, talk && NetLink.mic(this) && Build.VERSION.SDK_INT >= 30 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : quiet); }
        catch (RuntimeException e) { Diary.add("link service without microphone"); startForeground(11, n, quiet); }
        if (NetLink.links(this).isEmpty()) { stopSelf(id); return START_NOT_STICKY; }
        return START_STICKY;
    }
}

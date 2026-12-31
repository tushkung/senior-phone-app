package com.tas.seniorphone;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Keeps this app alive so that internet calls can ring. The work is done in NetLink. */
public class LinkService extends Service {
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(11, new Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_phone).setContentTitle("รอรับสายผ่านเน็ต").setOngoing(true).build());
        return START_STICKY;
    }
}

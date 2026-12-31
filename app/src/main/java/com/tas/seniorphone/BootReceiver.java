package com.tas.seniorphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if ("battery".equals(i.getAction())) { App.look(); return; }
        NetLink.refresh(c);
        if ("link".equals(i.getAction())) { Trouble.look(c); return; }
        Diary.add("system " + String.valueOf(i.getAction()).replaceAll(".*\\.", ""));
        Reminders.scheduleAll(c);
        Reminders.recover(c);
    }
}

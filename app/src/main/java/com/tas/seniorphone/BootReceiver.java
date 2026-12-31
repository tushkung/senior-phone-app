package com.tas.seniorphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { Reminders.scheduleAll(c); if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) Reminders.afterBoot(c); }
}

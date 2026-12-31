package com.tas.seniorfamily;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart, after an update, and every quarter of an hour: is the connection still there? */
public class Wake extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if ("no".equals(i.getAction())) { if (com.tas.seniornet.Calls.get() != null && com.tas.seniornet.Calls.get().id().equals(i.getStringExtra("call"))) com.tas.seniornet.Calls.get().end(); }
        else { App.me.refresh(); if ("link".equals(i.getAction())) Trouble.look(App.me); }
    }
}

package com.tas.seniorphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class CallActionReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        android.telecom.Call call = CallHub.byId(i.getIntExtra("id", 0));
        if (call == null) return;
        if ("answer".equals(i.getAction())) CallHub.answer(call);
        else if ("reject".equals(i.getAction())) CallHub.reject(call);
        else CallHub.end(call);
    }
}

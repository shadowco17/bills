package com.shadow.billtrack;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires when a reminder alarm goes off. */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String title = i.getStringExtra("title");
        String key = i.getStringExtra("key");
        if (title == null || key == null) return;
        Reminders.fired(c, key, title, i.getStringExtra("text"));
    }
}

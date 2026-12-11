package com.shadow.billtrack;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires when a reminder alarm goes off. */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String title = i.getStringExtra("title");
        if (title == null) return;
        Reminders.show(c, i.getIntExtra("id", 2), title, i.getStringExtra("text"));
    }
}

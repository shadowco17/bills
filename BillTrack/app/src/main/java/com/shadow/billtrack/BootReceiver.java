package com.shadow.billtrack;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarms are wiped on reboot or app update, so put them back. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Reminders.scheduleAll(c);
        Updater.schedule(c);        // background update checks
        BillsWidget.updateAll(c);   // recount "due in N days" after reboot / clock change
    }
}

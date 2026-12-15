package com.shadow.billtrack;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Background update check (alarm) and the notification's "Not now" / swipe-away. */
public class UpdateReceiver extends BroadcastReceiver {
    static final String ACTION_CHECK = "com.shadow.billtrack.UPDATE_CHECK";
    static final String ACTION_LATER = "com.shadow.billtrack.UPDATE_LATER";

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (ACTION_LATER.equals(a)) { Updater.decline(c, i.getIntExtra("code", 0)); return; }
        if (ACTION_CHECK.equals(a)) {
            final PendingResult pr = goAsync();
            final Context app = c.getApplicationContext();
            new Thread(() -> { try { Updater.backgroundCheck(app); Beta.check(app, true); } finally { pr.finish(); } }).start();
        }
    }
}

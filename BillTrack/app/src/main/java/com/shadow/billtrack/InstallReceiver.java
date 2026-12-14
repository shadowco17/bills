package com.shadow.billtrack;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Gets Android's install status. When Android needs the user to confirm, it opens the Install prompt. */
public class InstallReceiver extends BroadcastReceiver {
    static volatile String lastMessage = null;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm;
            if (android.os.Build.VERSION.SDK_INT >= 33) confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            else confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { ctx.startActivity(confirm); } catch (Exception ignored) {}
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                Updater.decline(ctx, Updater.installingCode(ctx));   // "no": ask again with the next version
                lastMessage = "Update cancelled. Shadow Coin will ask again when the next version is out.";
            } else {
                lastMessage = "Update didn't install" + (msg == null ? "." : ": " + msg);
            }
        }
        // On success Android restarts the app with the new version.
    }
}

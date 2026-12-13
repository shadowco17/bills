package com.shadow.billtrack;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen widget with "+ Grocery" and "+ Gas" buttons that open the app at that entry. */
public class QuickWidget extends AppWidgetProvider {
    static final String EXTRA = "quick";

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_quick);
        v.setOnClickPendingIntent(R.id.qGroc, open(c, "groc", 11));
        v.setOnClickPendingIntent(R.id.qGas, open(c, "gas", 12));
        for (int id : ids) m.updateAppWidget(id, v);
    }

    private static PendingIntent open(Context c, String kind, int code) {
        Intent i = new Intent(c, MainActivity.class)
                .setAction("com.shadow.billtrack.QUICK_" + kind)
                .putExtra(EXTRA, kind)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}

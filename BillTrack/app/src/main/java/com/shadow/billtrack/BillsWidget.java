package com.shadow.billtrack;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Home-screen widget: leftover until payday + unpaid bills due in the next 7 days. */
public class BillsWidget extends AppWidgetProvider {
    static final String PREFS = "billtrack";
    static final String KEY = "widget";
    private static final int[] ROW = {R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5};
    private static final int[] NAME = {R.id.name1, R.id.name2, R.id.name3, R.id.name4, R.id.name5};
    private static final int[] WHEN = {R.id.when1, R.id.when2, R.id.when3, R.id.when4, R.id.when5};
    private static final int[] AMT = {R.id.amt1, R.id.amt2, R.id.amt3, R.id.amt4, R.id.amt5};
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MMM d", Locale.US);

    /** Called from the page (via MainActivity bridge) whenever data changes. */
    static void save(Context c, String json) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply();
        updateAll(c);
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, BillsWidget.class));
        for (int id : ids) m.updateAppWidget(id, build(c));
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) m.updateAppWidget(id, build(c));
    }

    private static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bills);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, 10, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        for (int r : ROW) v.setViewVisibility(r, View.GONE);
        v.setViewVisibility(R.id.more, View.GONE);

        String raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null);
        if (raw == null) {
            v.setTextViewText(R.id.left, "Open app");
            v.setTextViewText(R.id.empty, "Open Shadow Coin once to fill this in");
            v.setViewVisibility(R.id.empty, View.VISIBLE);
            return v;
        }
        try {
            JSONObject d = new JSONObject(raw);
            LocalDate today = LocalDate.now();
            v.setTextViewText(R.id.left, d.optString("left", "$0.00"));
            v.setTextColor(R.id.left, d.optBoolean("neg") ? 0xFFF87171 : 0xFF2DD4BF);
            String pd = d.optString("payday", "");
            if (!pd.isEmpty()) {
                LocalDate p = LocalDate.parse(pd);
                long n = ChronoUnit.DAYS.between(today, p);
                v.setTextViewText(R.id.leftLbl, n >= 0 ? "Left over until " + p.format(MD) + " payday · " + n + "d" : "Left over");
            }

            JSONArray bills = d.optJSONArray("bills");
            int shown = 0, extra = 0;
            for (int i = 0; bills != null && i < bills.length(); i++) {
                JSONObject b = bills.getJSONObject(i);
                LocalDate due = LocalDate.parse(b.getString("due"));
                long days = ChronoUnit.DAYS.between(today, due);
                if (days > 7) continue;                       // only the 7-day window
                if (shown >= ROW.length) { extra++; continue; }
                String when = days < 0 ? (-days) + (days == -1 ? " day late" : " days late")
                        : days == 0 ? "Due today" : days == 1 ? "Due tomorrow" : "Due " + due.format(MD) + " · " + days + "d";
                v.setViewVisibility(ROW[shown], View.VISIBLE);
                v.setTextViewText(NAME[shown], b.optString("name"));
                v.setTextViewText(WHEN[shown], when);
                v.setTextColor(WHEN[shown], days < 0 ? 0xFFF87171 : days <= 2 ? 0xFFFBBF24 : 0xFF8FA5A1);
                v.setTextViewText(AMT[shown], b.optString("amt"));
                shown++;
            }
            v.setViewVisibility(R.id.empty, shown == 0 ? View.VISIBLE : View.GONE);
            v.setTextViewText(R.id.empty, "Nothing due in the next 7 days");
            if (extra > 0) {
                v.setTextViewText(R.id.more, "+" + extra + " more");
                v.setViewVisibility(R.id.more, View.VISIBLE);
            }
        } catch (Exception e) {
            v.setTextViewText(R.id.empty, "Open Shadow Coin to refresh");
            v.setViewVisibility(R.id.empty, View.VISIBLE);
        }
        return v;
    }
}

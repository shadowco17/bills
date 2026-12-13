package com.shadow.billtrack;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Home-screen widget: leftover until payday + a scrollable list of unpaid bills due in the next 7 days. */
public class BillsWidget extends AppWidgetProvider {
    static final String PREFS = "billtrack";
    static final String KEY = "widget";
    static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MMM d", Locale.US);

    /** One bill row as shown in the widget list. */
    static final class Row {
        final String name, amt, when; final int whenColor;
        Row(String name, String amt, String when, int whenColor) { this.name = name; this.amt = amt; this.when = when; this.whenColor = whenColor; }
    }

    /** Called from the page (via MainActivity bridge) whenever data changes. */
    static void save(Context c, String json) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply();
        updateAll(c);
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, BillsWidget.class));
        refresh(c, m, ids);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { refresh(c, m, ids); }

    private static void refresh(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) m.updateAppWidget(id, build(c, id));
        m.notifyAppWidgetViewDataChanged(ids, R.id.list);   // re-runs the list (and its day counts)
    }

    static JSONObject data(Context c) {
        String raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null);
        try { return raw == null ? null : new JSONObject(raw); } catch (Exception e) { return null; }
    }

    /** Unpaid bills due within 7 days (or late), with day counts worked out for today. */
    static List<Row> rows(Context c) {
        List<Row> out = new ArrayList<>();
        JSONObject d = data(c);
        if (d == null) return out;
        LocalDate today = LocalDate.now();
        JSONArray bills = d.optJSONArray("bills");
        for (int i = 0; bills != null && i < bills.length(); i++) {
            try {
                JSONObject b = bills.getJSONObject(i);
                LocalDate due = LocalDate.parse(b.getString("due"));
                long days = ChronoUnit.DAYS.between(today, due);
                if (days > 7) continue;
                String day = "Due " + ordinal(due.getDayOfMonth());
                String when = days == 0 ? "Due today"
                        : days == 1 ? "Due tomorrow"
                        : days == -1 ? "Due yesterday · late"
                        : days < 0 ? day + " · " + (-days) + "d late"
                        : day + " · " + days + "d";
                // late: 1-2d yellow, 3-6d deep amber, 7d+ red · due today/tomorrow: teal · later: grey
                int color = days <= -7 ? 0xFFF87171
                        : days <= -3 ? 0xFFF59E0B
                        : days < 0 ? 0xFFFDE047
                        : days <= 1 ? 0xFF2DD4BF
                        : 0xFF8FA5A1;
                out.add(new Row(b.optString("name"), b.optString("amt"), when, color));
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** 1st, 2nd, 3rd, 4th ... 11th, 12th, 13th ... 21st */
    static String ordinal(int n) {
        String suf = (n % 100 >= 11 && n % 100 <= 13) ? "th" : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th";
        return n + suf;
    }

    private static RemoteViews build(Context c, int widgetId) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bills);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent tap = PendingIntent.getActivity(c, 10, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(R.id.head, tap);
        v.setOnClickPendingIntent(R.id.empty, tap);

        // scrollable list, filled by BillsWidgetService; tapping a row opens the app
        Intent svc = new Intent(c, BillsWidgetService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        v.setRemoteAdapter(R.id.list, svc);
        v.setEmptyView(R.id.list, R.id.empty);
        v.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(c, 13,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        JSONObject d = data(c);
        if (d == null) {
            v.setTextViewText(R.id.left, "Open app");
            v.setTextViewText(R.id.empty, "Open Shadow Coin once to fill this in");
            return v;
        }
        v.setTextViewText(R.id.left, d.optString("left", "$0.00"));
        v.setTextColor(R.id.left, d.optBoolean("neg") ? 0xFFF87171 : 0xFF2DD4BF);
        String pd = d.optString("payday", "");
        if (!pd.isEmpty()) {
            try {
                LocalDate p = LocalDate.parse(pd);
                long n = ChronoUnit.DAYS.between(LocalDate.now(), p);
                v.setTextViewText(R.id.leftLbl, n >= 0 ? "Left over until " + p.format(MD) + " payday · " + n + "d" : "Left over");
            } catch (Exception ignored) { }
        }
        int count = rows(c).size();
        v.setTextViewText(R.id.count, count > 0 ? "DUE IN THE NEXT 7 DAYS · " + count : "DUE IN THE NEXT 7 DAYS");
        v.setTextViewText(R.id.empty, "Nothing due in the next 7 days");
        return v;
    }
}

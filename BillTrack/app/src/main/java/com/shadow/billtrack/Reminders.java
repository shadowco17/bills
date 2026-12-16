package com.shadow.billtrack;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/** Stores the reminder list from the page and schedules one alarm per reminder. */
final class Reminders {
    private static final String PREFS = "billtrack";
    private static final String KEY_EVENTS = "events";
    private static final String KEY_CODES = "codes";
    private static final String KEY_WAITING = "waiting";   // scheduled but not shown yet, one "time|title" each
    private static final String CHANNEL = "bills";
    private static final int MAX_ALARMS = 200;

    private Reminders() {}

    static void save(Context c, String json) {
        prefs(c).edit().putString(KEY_EVENTS, json).apply();
    }

    static synchronized void scheduleAll(Context c) {
        SharedPreferences p = prefs(c);
        AlarmManager am = c.getSystemService(AlarmManager.class);

        // cancel everything scheduled last time
        for (String code : p.getString(KEY_CODES, "").split(",")) {
            if (code.isEmpty()) continue;
            PendingIntent old = pending(c, Integer.parseInt(code), null, null, null, PendingIntent.FLAG_NO_CREATE);
            if (old != null) { am.cancel(old); old.cancel(); }
        }

        StringBuilder codes = new StringBuilder();
        Set<String> was = p.getStringSet(KEY_WAITING, new HashSet<>()), waiting = new HashSet<>();
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0); day.set(Calendar.MINUTE, 0); day.set(Calendar.SECOND, 0); day.set(Calendar.MILLISECOND, 0);
        try {
            JSONArray events = new JSONArray(p.getString(KEY_EVENTS, "[]"));
            long now = System.currentTimeMillis();
            int n = 0;
            for (int i = 0; i < events.length() && n < MAX_ALARMS; i++) {
                JSONObject e = events.getJSONObject(i);
                long at = e.getLong("at");
                String key = at + "|" + e.getString("title");
                if (at <= now) {
                    // Android can run a reminder a little late. If the app was opened, updated or restarted before it ran, show it now.
                    if (at >= day.getTimeInMillis() && was.contains(key)) show(c, key.hashCode(), e.getString("title"), e.getString("text"));
                    continue;
                }
                waiting.add(key);
                int code = 1000 + n;
                PendingIntent pi = pending(c, code, e.getString("title"), e.getString("text"), key, PendingIntent.FLAG_UPDATE_CURRENT);
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                codes.append(code).append(',');
                n++;
            }
        } catch (JSONException ignored) { }
        p.edit().putString(KEY_CODES, codes.toString()).putStringSet(KEY_WAITING, waiting).commit();
    }

    /** A reminder's alarm went off: show it, unless it was already shown as a late one. */
    static synchronized void fired(Context c, String key, String title, String text) {
        SharedPreferences p = prefs(c);
        Set<String> waiting = new HashSet<>(p.getStringSet(KEY_WAITING, new HashSet<>()));
        if (!waiting.remove(key)) return;
        p.edit().putStringSet(KEY_WAITING, waiting).commit();
        show(c, key.hashCode(), title, text);
    }

    static void show(Context c, int id, String title, String text) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT));

        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF2DD4BF)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build();
        nm.notify(id, n);
    }

    private static PendingIntent pending(Context c, int code, String title, String text, String key, int flag) {
        Intent i = new Intent(c, ReminderReceiver.class);
        if (title != null) {
            i.putExtra("key", key);
            i.putExtra("title", title);
            i.putExtra("text", text);
        }
        return PendingIntent.getBroadcast(c, code, i, flag | PendingIntent.FLAG_IMMUTABLE);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

package com.shadow.billtrack;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

/** Saves Chime's transaction alerts (and EBT/SNAP balance alerts from any app) so the page can log them. Nothing leaves the phone. */
public class ChimeListener extends NotificationListenerService {
    static final String PREFS = "chime_notifs";
    static final String[] APPS = { "com.onedebit.chime" };
    static Runnable onNew;
    /** EBT/SNAP balance alerts (Propel, ConnectEBT, state EBT apps...): must mention EBT/SNAP and a dollar amount */
    private static final java.util.regex.Pattern EBT = java.util.regex.Pattern.compile("(?i)\\b(ebt|snap|food (stamps?|benefits?)|propel)\\b");

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        boolean chime = false;
        for (String p : APPS) if (p.equals(sbn.getPackageName())) chime = true;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle e = n.extras;
        String title = str(e.getCharSequence(Notification.EXTRA_TITLE));
        CharSequence big = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
        String text = big != null ? big.toString() : str(e.getCharSequence(Notification.EXTRA_TEXT));
        if (text.isEmpty() && title.isEmpty()) return;
        String all = title + " " + text;
        boolean ebt = !chime && EBT.matcher(all).find() && all.contains("$");
        if (!chime && !ebt) return;
        String id = sbn.getPackageName() + "|" + (title + "|" + text).hashCode() + "|" + (sbn.getPostTime() / 60000);
        add(this, id, title, text, sbn.getPostTime(), ebt ? "ebt" : "chime");
        Runnable r = onNew;
        if (r != null) r.run();
    }

    private static String str(CharSequence c) { return c == null ? "" : c.toString(); }

    static synchronized void add(Context ctx, String id, String title, String text, long at, String src) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(sp.getString("q", "[]"));
            for (int i = 0; i < a.length(); i++) if (id.equals(a.getJSONObject(i).optString("id"))) return;
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("title", title); o.put("text", text); o.put("at", at); o.put("src", src);
            a.put(o);
            while (a.length() > 300) a.remove(0);
            sp.edit().putString("q", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    static synchronized String take(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        String q = sp.getString("q", "[]");
        sp.edit().putString("q", "[]").apply();
        return q;
    }
}

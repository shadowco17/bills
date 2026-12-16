package com.shadow.billtrack;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.provider.Telephony;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

/** Saves Chime's transaction alerts, EBT/SNAP balance alerts and (only if turned on) new-bill alerts so the page can log them. Nothing leaves the phone. */
public class ChimeListener extends NotificationListenerService {
    static final String PREFS = "chime_notifs";
    static final String[] APPS = { "com.onedebit.chime" };
    static Runnable onNew;
    /** EBT/SNAP balance alerts (Propel, ConnectEBT, state EBT apps...): must mention EBT/SNAP and a dollar amount */
    private static final java.util.regex.Pattern EBT = java.util.regex.Pattern.compile("(?i)\\b(ebt|snap|food (stamps?|benefits?)|propel)\\b");

    /** New-bill alerts ("The bill for ... is ready. The amount of $355.00 is due on 12/31"): off until the user turns it on */
    private static final java.util.regex.Pattern BILL = java.util.regex.Pattern.compile("(?i)\\b(bill|statement|invoice|amount|payment|balance)\\b");
    private static final java.util.regex.Pattern DUE = java.util.regex.Pattern.compile("(?i)\\b(due|ready|available)\\b");
    private static final java.util.regex.Pattern MONEY = java.util.regex.Pattern.compile("\\$\\s?\\d");
    /** Texts count only from company short codes and numbers, never from saved contacts */
    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("[+\\d\\s().-]{4,}");
    private static volatile ChimeListener self;

    @Override public void onListenerConnected() { self = this; scanBills(); }
    @Override public void onListenerDisconnected() { self = null; }

    static void setBills(Context ctx, boolean on) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean was = sp.getBoolean("bills", false);
        sp.edit().putBoolean("bills", on).apply();
        ChimeListener l = self;
        if (on && !was && l != null) l.scanBills();
    }

    /** Picks up bill alerts that are already sitting in the notification shade */
    private void scanBills() {
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all == null) return;
            boolean any = false;
            for (StatusBarNotification s : all) any |= bill(s);
            Runnable r = onNew;
            if (any && r != null) r.run();
        } catch (Exception ignored) {}
    }

    /** Never lets an odd notification from another app stop the Chime reader */
    private boolean bill(StatusBarNotification sbn) {
        try { return readBill(sbn); } catch (Exception e) { return false; }
    }

    private boolean readBill(StatusBarNotification sbn) {
        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("bills", false)) return false;
        String pkg = sbn.getPackageName();
        if (pkg.startsWith("com.shadow.billtrack")) return false;   // our own reminders
        for (String p : APPS) if (p.equals(pkg)) return false;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;
        Bundle e = n.extras;
        String title = str(e.getCharSequence(Notification.EXTRA_TITLE));
        CharSequence big = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
        String text = big != null ? big.toString() : str(e.getCharSequence(Notification.EXTRA_TEXT));
        String all = title + " " + text;
        if (!MONEY.matcher(all).find() || !BILL.matcher(all).find() || !DUE.matcher(all).find()) return false;
        boolean msg = Notification.CATEGORY_MESSAGE.equals(n.category) || pkg.equals(Telephony.Sms.getDefaultSmsPackage(this));
        if (msg && !NUMBER.matcher(title.trim()).matches()) return false;
        if (Notification.CATEGORY_EMAIL.equals(n.category)) return false;
        JSONObject o = new JSONObject();
        try { o.put("pkg", pkg); o.put("app", label(e, pkg)); o.put("msg", msg); } catch (Exception ignored) {}
        add(this, pkg + "|" + (title + "|" + text).hashCode() + "|" + (sbn.getPostTime() / 60000), title, text, sbn.getPostTime(), "bill", o);
        return true;
    }

    /** The posting app's name; Android may hide other apps, so use the copy that comes with the notification first */
    private String label(Bundle e, String pkg) {
        try {
            ApplicationInfo ai = e.getParcelable("android.appInfo");
            if (ai == null) ai = getPackageManager().getApplicationInfo(pkg, 0);
            String s = String.valueOf(getPackageManager().getApplicationLabel(ai));
            return s.equals(pkg) ? "" : s;
        } catch (Exception ex) { return ""; }
    }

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
        if (!chime && !ebt) {
            if (bill(sbn)) { Runnable b = onNew; if (b != null) b.run(); }
            return;
        }
        String id = sbn.getPackageName() + "|" + (title + "|" + text).hashCode() + "|" + (sbn.getPostTime() / 60000);
        add(this, id, title, text, sbn.getPostTime(), ebt ? "ebt" : "chime", new JSONObject());
        Runnable r = onNew;
        if (r != null) r.run();
    }

    private static String str(CharSequence c) { return c == null ? "" : c.toString(); }

    static synchronized void add(Context ctx, String id, String title, String text, long at, String src, JSONObject o) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(sp.getString("q", "[]"));
            for (int i = 0; i < a.length(); i++) if (id.equals(a.getJSONObject(i).optString("id"))) return;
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

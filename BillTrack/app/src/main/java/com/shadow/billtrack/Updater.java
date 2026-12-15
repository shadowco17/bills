package com.shadow.billtrack;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-updater. Checks the latest GitHub release, downloads the APK into the app's private
 * cache (in the background too), and hands it to Android's installer. Android always asks the
 * user to tap Install for apps outside the Play Store.
 *
 * Asking rule: if the user says no (Not now / Later / cancels the install), don't ask again
 * until a newer version is out, and never more than once a week.
 */
public final class Updater {
    public interface Events { void send(JSONObject event); }

    static final String REPO = "shadowco17/bills";
    /** Release file with the previous version, built so it installs over the newest one. */
    private static final String PREVIOUS = "previous-version.bin";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final Pattern TAG_NUM = Pattern.compile("(\\d+)\\s*$");
    private static final String CHANNEL = "updates";
    static final int NOTIF_ID = 77;
    private static final long WEEK = 7L * 24 * 3600 * 1000;
    private static volatile boolean busy = false;

    private Updater() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("billtrack", Context.MODE_PRIVATE); }

    private static int versionCode(Context ctx) {
        try {
            PackageInfo p = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) { return 0; }
    }

    /** Release number this install counts as (see verCode in build.gradle.kts). */
    static int currentCode(Context ctx) { return versionCode(ctx) / 10; }

    /** True after "Go back": running the previous version, so the release it replaced isn't offered again. */
    static boolean wentBack(Context ctx) { return versionCode(ctx) % 10 != 0; }

    static String currentName(Context ctx) {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    private static File dir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "update");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File apkFor(Context ctx, int code) { return new File(dir(ctx), "update-" + code + ".apk"); }

    /** Deletes downloaded APKs that are already installed or older (called on every app start). */
    static void cleanup(Context ctx) {
        if (busy) return;
        int cur = currentCode(ctx);
        File[] fs = dir(ctx).listFiles();
        if (fs == null) return;
        for (File f : fs) {
            Matcher m = Pattern.compile("update-(\\d+)\\.apk").matcher(f.getName());
            if (!m.matches() || Integer.parseInt(m.group(1)) <= cur) f.delete();
        }
    }

    /** True when a newer version has already been downloaded and is ready to install. */
    static boolean ready(Context ctx, int code) { return code > currentCode(ctx) && apkFor(ctx, code).length() > 0; }

    /* ---------- the asking rule ---------- */
    static boolean autoOn(Context ctx) { return prefs(ctx).getBoolean("autoUpdate", true); }

    static void setAuto(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("autoUpdate", on).apply();
        schedule(ctx);
    }

    /** The user said no to this version. */
    static void decline(Context ctx, int code) {
        if (code <= 0) return;   // cancelled going back, not an update
        prefs(ctx).edit().putInt("declinedCode", Math.max(code, prefs(ctx).getInt("declinedCode", 0)))
                .putLong("declinedAt", System.currentTimeMillis()).apply();
        android.app.NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_ID);
    }

    /** May we ask about this version? No if it was turned down, or anything was turned down this week. */
    static boolean mayAsk(Context ctx, int code) {
        SharedPreferences p = prefs(ctx);
        int dc = p.getInt("declinedCode", 0);
        long at = p.getLong("declinedAt", 0);
        if (dc == 0) return true;
        if (code <= dc) return false;
        return System.currentTimeMillis() - at >= WEEK;
    }

    /** Remembers the version being installed so a cancelled install counts as "no". */
    static void markInstalling(Context ctx, int code) { prefs(ctx).edit().putInt("installingCode", code).apply(); }
    static int installingCode(Context ctx) { return prefs(ctx).getInt("installingCode", 0); }

    /* ---------- background checks (about twice a day, also when the app is closed) ---------- */
    static void schedule(Context ctx) {
        if (!BuildConfig.SELF_UPDATE) return;   // Play version: Google Play handles updates
        AlarmManager am = ctx.getSystemService(AlarmManager.class);
        Intent i = new Intent(ctx, UpdateReceiver.class).setAction(UpdateReceiver.ACTION_CHECK);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 9100, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        if (!autoOn(ctx)) return;
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_HOUR,
                AlarmManager.INTERVAL_HALF_DAY, pi);
    }

    /** Background: check, download if newer, then notify (respecting the asking rule). */
    static void backgroundCheck(Context ctx) {
        if (!BuildConfig.SELF_UPDATE || !autoOn(ctx) || busy) return;
        try {
            JSONObject info = checkNow(ctx);
            if (!info.optBoolean("newer")) return;
            int code = info.optInt("latestCode");
            if (!mayAsk(ctx, code)) return;
            if (!ready(ctx, code)) downloadNow(ctx, info.optString("url"), code, null);
            if (ready(ctx, code)) notifyReady(ctx, info.optString("latest"), code);
        } catch (Exception ignored) {}
    }

    static void notifyReady(Context ctx, String tag, int code) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT));
        Intent install = new Intent(ctx, MainActivity.class).putExtra(MainActivity.EXTRA_INSTALL, code)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent later = new Intent(ctx, UpdateReceiver.class).setAction(UpdateReceiver.ACTION_LATER).putExtra("code", code);
        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pInstall = PendingIntent.getActivity(ctx, 9101, install, f);
        PendingIntent pLater = PendingIntent.getBroadcast(ctx, 9102, later, f);
        Notification n = new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF2DD4BF)
                .setContentTitle("Shadow Coin " + tag + " is ready")
                .setContentText("Downloaded. Tap Install to update.")
                .setContentIntent(pInstall)
                .setDeleteIntent(pLater)            // swiping it away counts as "not now"
                .addAction(new Notification.Action.Builder(null, "Install", pInstall).build())
                .addAction(new Notification.Action.Builder(null, "Not now", pLater).build())
                .setAutoCancel(true)
                .build();
        nm.notify(NOTIF_ID, n);
    }

    /* ---------- install permission ---------- */
    static boolean canInstall(Context ctx) {
        if (!BuildConfig.SELF_UPDATE) return false;   // no install permission in this version; asking Android would crash the app
        return Build.VERSION.SDK_INT < 26 || ctx.getPackageManager().canRequestPackageInstalls();
    }

    static void openInstallPermission(Context ctx) {
        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { ctx.startActivity(i); } catch (Exception e) {
            Intent j = new Intent(Settings.ACTION_SECURITY_SETTINGS);
            j.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { ctx.startActivity(j); } catch (Exception ignored) {}
        }
    }

    /* ---------- core steps ---------- */
    private static JSONObject ev(String type) {
        JSONObject o = new JSONObject();
        try { o.put("type", type); } catch (Exception ignored) {}
        return o;
    }

    private static JSONObject err(String msg) {
        JSONObject o = ev("error");
        try { o.put("msg", msg); } catch (Exception ignored) {}
        return o;
    }

    /** Looks up the newest release: {type:"check", current, latest, latestCode, newer, url, size, notes, ready, mayAsk}. */
    static JSONObject checkNow(Context ctx) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "ShadowCoin-Updater");
        int code = c.getResponseCode();
        if (code != 200) { c.disconnect(); throw new Exception(code == 403 ? "GitHub is busy right now. Try again in a bit." : "Couldn't check for updates (" + code + ")."); }
        JSONObject rel = new JSONObject(readAll(c.getInputStream()));
        c.disconnect();
        String tag = rel.optString("tag_name", "");
        Matcher m = TAG_NUM.matcher(tag);
        int latest = m.find() ? Integer.parseInt(m.group(1)) : 0;
        String url = null, prevUrl = null; long size = 0;
        JSONArray assets = rel.optJSONArray("assets");
        if (assets != null) for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            String name = a.optString("name");
            if (PREVIOUS.equals(name)) prevUrl = a.optString("browser_download_url");
            else if (url == null && name.toLowerCase().endsWith(".apk")) { url = a.optString("browser_download_url"); size = a.optLong("size"); }
        }
        int cur = currentCode(ctx);
        JSONObject o = ev("check");
        o.put("current", currentName(ctx));
        o.put("currentCode", cur);
        o.put("latest", tag);
        o.put("latestCode", latest);
        o.put("newer", url != null && latest > cur);
        o.put("url", url == null ? "" : url);
        o.put("size", size);
        // the go-back file only fits the release it was made for
        o.put("prevUrl", prevUrl != null && latest == cur && !wentBack(ctx) ? prevUrl : "");
        o.put("wentBack", wentBack(ctx));
        o.put("notes", rel.optString("body", ""));
        o.put("ready", ready(ctx, latest));
        o.put("mayAsk", mayAsk(ctx, latest));
        return o;
    }

    /** "Go back": installs the previous version over this one (file number 0, never reused). */
    static void goBack(final Context ctx, final String url, final Events out) {
        if (!busy) apkFor(ctx, 0).delete();
        download(ctx, url, 0, out);
    }

    /** Downloads the APK for this version into the private cache. Only GitHub release links are accepted. */
    static File downloadNow(Context ctx, String url, int code, Events out) throws Exception {
        if (url == null || !url.startsWith("https://github.com/" + REPO + "/releases/download/")) throw new Exception("That update link doesn't look right.");
        File done = apkFor(ctx, code);
        if (done.length() > 0) return done;
        if (busy) throw new Exception("Already downloading.");
        busy = true;
        File part = new File(dir(ctx), "update-" + code + ".part");
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent", "ShadowCoin-Updater");
            int rc = c.getResponseCode();
            if (rc != 200) throw new Exception("Download failed (" + rc + ").");
            long total = c.getContentLengthLong();
            try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(part)) {
                byte[] buf = new byte[65536];
                long got = 0; int lastPct = -1; int n;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    got += n;
                    int pct = total > 0 ? (int) (got * 100 / total) : -1;
                    if (out != null && pct != lastPct && (pct % 5 == 0 || pct < 0)) {
                        lastPct = pct;
                        JSONObject p = ev("progress"); p.put("pct", pct); p.put("done", got); p.put("total", total);
                        out.send(p);
                    }
                }
            }
            c.disconnect();
            if (!part.renameTo(done)) throw new Exception("Couldn't save the download.");
            return done;
        } catch (Exception e) {
            part.delete();
            throw e;
        } finally {
            busy = false;
        }
    }

    /** Hands a downloaded APK to Android's PackageInstaller (which shows the Install prompt), then deletes it. */
    static void installFile(Context ctx, File apk, int code) throws Exception {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(params);
        PackageInstaller.Session s = pi.openSession(id);
        try (InputStream in = new FileInputStream(apk); OutputStream o = s.openWrite("ShadowCoin.apk", 0, apk.length())) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            s.fsync(o);
        }
        apk.delete(); // Android has its own copy now
        markInstalling(ctx, code);
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_ID);
        Intent cb = new Intent(ctx, InstallReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent p = PendingIntent.getBroadcast(ctx, id, cb, flags);
        s.commit(p.getIntentSender());
        s.close();
    }

    /* ---------- the in-app flow (events go to the page as window.__upd) ---------- */
    static void check(final Context ctx, final Events out) {
        new Thread(() -> {
            try { out.send(checkNow(ctx)); }
            catch (Exception e) { out.send(err(e.getMessage() != null && !e.getMessage().startsWith("Unable") ? e.getMessage() : "Couldn't reach GitHub. Check your connection.")); }
        }).start();
    }

    /** Downloads (unless already downloaded) and starts the install. */
    static void download(final Context ctx, final String url, final int code, final Events out) {
        new Thread(() -> {
            try {
                if (!canInstall(ctx)) { out.send(ev("needPermission")); return; }
                File apk = downloadNow(ctx, url, code, out);
                out.send(ev("downloaded"));
                installFile(ctx, apk, code);
                out.send(ev("installing"));
            } catch (Exception e) {
                String m = e.getMessage();
                out.send(err(m != null && (m.startsWith("Download") || m.startsWith("That") || m.startsWith("Already") || m.startsWith("Couldn't")) ? m : "Download failed. Check your connection and try again."));
            }
        }).start();
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }
}

package com.shadow.billtrack;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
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
 * Self-updater: checks the latest GitHub release, downloads the APK into the app's
 * private cache, hands it to Android's installer and deletes the file right after.
 * Android always asks the user to tap Install for apps outside the Play Store.
 */
public final class Updater {
    public interface Events { void send(JSONObject event); }

    static final String REPO = "shadowco17/bills";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final Pattern TAG_NUM = Pattern.compile("(\\d+)\\s*$");
    private static volatile boolean busy = false;

    private Updater() {}

    static int currentCode(Context ctx) {
        try {
            PackageInfo p = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) { return 0; }
    }

    static String currentName(Context ctx) {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    private static File dir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "update");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Removes any leftover downloaded APKs (called on every app start). */
    static void cleanup(Context ctx) {
        if (busy) return;
        File[] fs = dir(ctx).listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    /** Can this app ask Android to install updates? ("Install unknown apps" for Shadow Coin) */
    static boolean canInstall(Context ctx) {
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

    /** Looks up the newest release and reports {type:"check", current, latest, newer, url, size, notes}. */
    static void check(final Context ctx, final Events out) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "ShadowCoin-Updater");
                int code = c.getResponseCode();
                if (code != 200) { out.send(err(code == 403 ? "GitHub is busy right now. Try again in a bit." : "Couldn't check for updates (" + code + ").")); c.disconnect(); return; }
                JSONObject rel = new JSONObject(readAll(c.getInputStream()));
                c.disconnect();
                String tag = rel.optString("tag_name", "");
                Matcher m = TAG_NUM.matcher(tag);
                int latest = m.find() ? Integer.parseInt(m.group(1)) : 0;
                String url = null; long size = 0;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").toLowerCase().endsWith(".apk")) { url = a.optString("browser_download_url"); size = a.optLong("size"); break; }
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
                o.put("notes", rel.optString("body", ""));
                out.send(o);
            } catch (Exception e) {
                out.send(err("Couldn't reach GitHub. Check your connection."));
            }
        }).start();
    }

    /** Downloads the APK (reporting progress) and starts the install. Only GitHub links are accepted. */
    static void download(final Context ctx, final String url, final Events out) {
        if (busy) return;
        if (url == null || !(url.startsWith("https://github.com/" + REPO + "/releases/download/"))) { out.send(err("That update link doesn't look right.")); return; }
        busy = true;
        new Thread(() -> {
            File apk = new File(dir(ctx), "update.apk");
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setRequestProperty("User-Agent", "ShadowCoin-Updater");
                int code = c.getResponseCode();
                if (code != 200) throw new Exception("Download failed (" + code + ").");
                long total = c.getContentLengthLong();
                InputStream in = c.getInputStream();
                OutputStream o = new FileOutputStream(apk);
                byte[] buf = new byte[65536];
                long done = 0; int lastPct = -1; int n;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    done += n;
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct != lastPct && (pct % 5 == 0 || pct < 0)) {
                        lastPct = pct;
                        JSONObject p = ev("progress"); p.put("pct", pct); p.put("done", done); p.put("total", total);
                        out.send(p);
                    }
                }
                o.close(); in.close(); c.disconnect();
                out.send(ev("downloaded"));
                install(ctx, apk, out);
            } catch (Exception e) {
                apk.delete();
                out.send(err(e.getMessage() != null && e.getMessage().startsWith("Download") ? e.getMessage() : "Download failed. Check your connection and try again."));
            } finally {
                busy = false;
            }
        }).start();
    }

    /** Hands the APK to Android's PackageInstaller, then deletes it. Android shows the Install prompt. */
    private static void install(Context ctx, File apk, Events out) throws Exception {
        if (!canInstall(ctx)) {
            apk.delete();
            out.send(ev("needPermission"));
            return;
        }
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
        Intent cb = new Intent(ctx, InstallReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent p = PendingIntent.getBroadcast(ctx, id, cb, flags);
        s.commit(p.getIntentSender());
        s.close();
        out.send(ev("installing"));
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }
}

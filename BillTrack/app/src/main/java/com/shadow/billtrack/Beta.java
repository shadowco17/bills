package com.shadow.billtrack;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Invite to the Google Play closed test. Off until beta.json on the download page says {"on": true, "id": "...", "form": "..."}.
 * Only reads that file; answers go to the Google Form the person opens themselves.
 */
final class Beta {
    private static final String URL_JSON = "https://shadowco17.github.io/bills/beta.json";
    static final String TITLE = "Help get Shadow Coin on Google Play";
    static final String TEXT = "We need a few testers for 14 days. Tap to see what's needed. It's optional.";
    static final int NOTIF_ID = 78;

    private Beta() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("billtrack", Context.MODE_PRIVATE); }

    /** The current invite as JSON, or "" when there isn't one. */
    static String saved(Context c) { return prefs(c).getString("beta", ""); }

    /** Looks for an invite. With notify, tells the person once per invite. Call off the main thread. */
    static void check(Context c, boolean notify) {
        if (!BuildConfig.SELF_UPDATE) return;   // already on Google Play
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(URL_JSON).openConnection();
            h.setConnectTimeout(15000);
            h.setReadTimeout(15000);
            h.setRequestProperty("User-Agent", "ShadowCoin");
            int code = h.getResponseCode();
            String text = "";
            if (code == 200) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                try (InputStream in = h.getInputStream()) { byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0 && o.size() < 20000) o.write(b, 0, n); }
                text = o.toString("UTF-8");
            }
            h.disconnect();
            if (code != 200 && code != 404) return;   // GitHub hiccup: keep what we have
            JSONObject j = code == 200 ? new JSONObject(text) : new JSONObject();
            String id = j.optString("id"), form = j.optString("form");
            boolean ok = j.optBoolean("on") && !id.isEmpty() && (form.startsWith("https://docs.google.com/forms/") || form.startsWith("https://forms.gle/"));
            prefs(c).edit().putString("beta", ok ? new JSONObject().put("id", id).put("form", form).toString() : "").apply();
            if (ok && notify && !id.equals(prefs(c).getString("betaTold", ""))) {
                told(c, id);
                Reminders.show(c, NOTIF_ID, TITLE, TEXT);
            }
        } catch (Exception ignored) {}
    }

    /** Don't notify about this invite again (it was shown in the app, or answered). */
    static void told(Context c, String id) { prefs(c).edit().putString("betaTold", id).apply(); }
}

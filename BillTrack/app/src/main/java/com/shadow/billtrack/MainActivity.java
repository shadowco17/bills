package com.shadow.billtrack;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

public class MainActivity extends Activity {
    private WebView web;
    private boolean pageReady = false;
    private String pendingQuick = null;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFF040807);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // keeps your data saved on the phone
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                runQuick();
            }
        });
        pendingQuick = getIntent().getStringExtra(QuickWidget.EXTRA);
        web.addJavascriptInterface(new Bridge(getApplicationContext()), "Android");
        setContentView(web);
        if (state != null) web.restoreState(state);
        else web.loadUrl("file:///android_asset/index.html");

        // Android 13+ needs permission to show notifications
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String q = intent.getStringExtra(QuickWidget.EXTRA);
        if (q != null) { pendingQuick = q; runQuick(); }
    }

    /** Widget quick-add: open Spending at the grocery or gas entry once the page is loaded. */
    private void runQuick() {
        if (!pageReady || pendingQuick == null || web == null) return;
        String kind = "gas".equals(pendingQuick) ? "gas" : "groc";
        pendingQuick = null;
        web.evaluateJavascript("window.__quick && window.__quick('" + kind + "')", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ChimeListener.onNew = () -> runOnUiThread(this::pushNotifs);
        pushNotifs();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ChimeListener.onNew = null;
    }

    private void pushNotifs() {
        if (web != null) web.evaluateJavascript("window.__notifs && window.__notifs()", null);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    /** Called from the page's JavaScript as window.Android */
    class Bridge {
        private final Context ctx;
        Bridge(Context ctx) { this.ctx = ctx; }

        /** Home-screen widget data (leftover + upcoming bills) */
        @JavascriptInterface
        public void widget(String json) { BillsWidget.save(ctx, json); }

        @JavascriptInterface
        public void sync(String json) {
            Reminders.save(ctx, json);
            Reminders.scheduleAll(ctx);
        }

        /** Chime notification reading */
        @JavascriptInterface
        public boolean notifAccess() {
            String flat = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(ctx.getPackageName());
        }

        @JavascriptInterface
        public void openNotifAccess() {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        }

        @JavascriptInterface
        public String takeNotifs() { return ChimeListener.take(ctx); }

        /** Opens a web link (e.g. the donation page) in the phone's browser */
        @JavascriptInterface
        public void openUrl(String url) {
            if (url == null || !url.startsWith("https://")) return;
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { ctx.startActivity(i); } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void test() {
            Reminders.show(ctx, 1, "Shadow Coin reminders are on", "You'll get bill and payday reminders at the time you picked.");
        }

        /** Network calls for the bank link (SimpleFIN). Answers via window.__nativeHttp(id, status, body). */
        @JavascriptInterface
        public void http(final String id, final String method, final String url, final String headersJson, final String body) {
            new Thread(() -> {
                int status = 0;
                String resp;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setRequestMethod(method);
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(45000);
                    JSONObject h = new JSONObject(headersJson == null || headersJson.isEmpty() ? "{}" : headersJson);
                    Iterator<String> keys = h.keys();
                    while (keys.hasNext()) { String k = keys.next(); c.setRequestProperty(k, h.getString(k)); }
                    byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
                    if ("POST".equals(method) || payload.length > 0) {
                        c.setDoOutput(true);
                        c.setFixedLengthStreamingMode(payload.length);
                        OutputStream o = c.getOutputStream();
                        o.write(payload);
                        o.close();
                    }
                    status = c.getResponseCode();
                    InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                    resp = in == null ? "" : readAll(in);
                    c.disconnect();
                } catch (Exception e) {
                    resp = String.valueOf(e.getMessage());
                }
                final String js = "window.__nativeHttp(" + JSONObject.quote(id) + "," + status + "," + JSONObject.quote(resp) + ")";
                runOnUiThread(() -> web.evaluateJavascript(js, null));
            }).start();
        }
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }
}

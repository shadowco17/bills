package com.shadow.billtrack;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.util.Base64;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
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
    private String pendingShare = null;
    private volatile boolean wantToken = false;
    private long lastClipStamp = -1;
    static final String EXTRA_INSTALL = "installUpdate";
    private int pendingInstall = 0;
    private static final int REQ_KEYGUARD = 41, REQ_BACKUP = 42, REQ_RESTORE = 43, REQ_IMAGE = 44, REQ_MOVE = 46;
    private FrameLayout root;
    private View lockView;
    private boolean locked = false, authing = false, ownScreen = false;
    private long stoppedAt = 0;
    private String pendingBackup = null;
    private Runnable afterAuth = null, afterAuthFail = null;
    static final String[] ICONS = {"teal", "purple", "blue", "pink", "gold", "red", "green"};
    private static final java.util.regex.Pattern TOKEN_LIKE = java.util.regex.Pattern.compile("[A-Za-z0-9+/_-]{40,}={0,2}");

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
                runShare();
                runInstall();
            }
        });
        pendingQuick = getIntent().getStringExtra(QuickWidget.EXTRA);
        pendingShare = sharedText(getIntent());
        web.addJavascriptInterface(new Bridge(getApplicationContext()), "Android");
        Updater.cleanup(getApplicationContext()); // delete update APKs that are already installed
        Updater.schedule(getApplicationContext()); // background update checks
        pendingInstall = getIntent().getIntExtra(EXTRA_INSTALL, 0);
        root = new FrameLayout(this);
        root.addView(web);
        lockView = buildLockView();
        root.addView(lockView);
        root.setBackgroundColor(0xFF040807);
        // Android 15+ draws the app behind the status bar, navigation bar and keyboard, so keep the content clear of them
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets in = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(in.left, in.top, in.right, in.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        // Android 16 no longer calls onBackPressed
        if (Build.VERSION.SDK_INT >= 36) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> handleBack(() -> moveTaskToBack(true)));
        }
        setContentView(root);
        if (lockOn(this)) lockNow(); else lockView.setVisibility(View.GONE);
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
        String sh = sharedText(intent);
        if (sh != null) { pendingShare = sh; runShare(); }
        int up = intent.getIntExtra(EXTRA_INSTALL, 0);
        if (up > 0) { pendingInstall = up; runInstall(); }
    }

    /** Widget quick-add: open Spending at the grocery or gas entry once the page is loaded. */
    private void runQuick() {
        if (!pageReady || pendingQuick == null || web == null) return;
        String kind = "gas".equals(pendingQuick) ? "gas" : "groc";
        pendingQuick = null;
        web.evaluateJavascript("window.__quick && window.__quick('" + kind + "')", null);
    }

    /** Install button on the "update ready" notification: install the downloaded version from here. */
    private void runInstall() {
        if (pendingInstall == 0 || !pageReady || locked) return;
        final int code = pendingInstall; pendingInstall = 0;
        final Context ctx = getApplicationContext();
        if (!Updater.ready(ctx, code)) { web.evaluateJavascript("window.__updInstallNow && window.__updInstallNow()", null); return; }
        if (!Updater.canInstall(ctx)) { web.evaluateJavascript("window.__updInstallNow && window.__updInstallNow()", null); return; }
        new Thread(() -> {
            try { Updater.installFile(ctx, Updater.apkFor(ctx, code), code); sendUpdate(updEvent("installing", "")); }
            catch (Exception e) { sendUpdate(updEvent("error", "Couldn't start the install. Try Settings > App updates.")); }
        }).start();
    }

    /** Text shared to Shadow Coin from another app (e.g. a SimpleFIN setup token). */
    private static String sharedText(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return null;
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        return t == null ? null : t.toString();
    }

    private void runShare() {
        if (!pageReady || pendingShare == null || web == null) return;
        String js = "window.__sfShare && window.__sfShare(" + JSONObject.quote(pendingShare) + ")";
        pendingShare = null;
        web.evaluateJavascript(js, null);
    }

    /** While the bank isn't linked, look for a freshly copied SimpleFIN token whenever the app comes back into view. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || !wantToken || !pageReady || web == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return;
            ClipDescription d = cm.getPrimaryClipDescription();
            if (d == null || !(d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || d.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))) return;
            // Only read a clip we haven't looked at yet (avoids Android's "pasted" toast on every return)
            if (Build.VERSION.SDK_INT >= 26) {
                long stamp = d.getTimestamp();
                if (stamp == lastClipStamp) return;
                lastClipStamp = stamp;
            }
            String text = clipText(cm);
            if (text == null || !TOKEN_LIKE.matcher(text).find()) return;
            web.evaluateJavascript("window.__sfClip && window.__sfClip(" + JSONObject.quote(text) + ")", null);
        } catch (Exception ignored) {}
    }

    private String clipText(ClipboardManager cm) {
        ClipData c = cm.getPrimaryClip();
        if (c == null || c.getItemCount() == 0) return null;
        CharSequence t = c.getItemAt(0).coerceToText(this);
        return t == null ? null : t.toString();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ownScreen = false;
        ChimeListener.onNew = () -> runOnUiThread(this::pushNotifs);
        pushNotifs();
        // Back from "Install unknown apps" settings, or the Install prompt was cancelled/failed
        if (web != null && pageReady) {
            String msg = InstallReceiver.lastMessage;
            InstallReceiver.lastMessage = null;
            if (msg != null) sendUpdate(updEvent("error", msg));
            web.evaluateJavascript("window.__updResume && window.__updResume(" + Updater.canInstall(this) + ")", null);
        }
    }

    private void sendUpdate(JSONObject e) {
        final String js = "window.__upd && window.__upd(" + e.toString() + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    private static JSONObject updEvent(String type, String msg) {
        JSONObject o = new JSONObject();
        try { o.put("type", type); o.put("msg", msg); } catch (Exception ignored) {}
        return o;
    }

    /** Back button: let the page close an open screen or return to Overview first. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBack(() -> MainActivity.super.onBackPressed());
    }

    private void handleBack(Runnable leave) {
        if (locked || web == null || !pageReady) { leave.run(); return; }
        web.evaluateJavascript("window.__back ? window.__back() : false", v -> {
            if (!"true".equals(v)) leave.run();
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!authing) stoppedAt = System.currentTimeMillis();
        if (!authing && !ownScreen && !isChangingConfigurations()) applyPendingIcon();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (lockOn(this) && !locked && stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 30000) lockNow();
        stoppedAt = 0;
    }

    /* ---------- app lock (fingerprint / face / phone PIN) ---------- */
    static boolean lockOn(Context c) { return c.getSharedPreferences("billtrack", MODE_PRIVATE).getBoolean("lock", false); }

    private boolean lockAvailable() {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    private View buildLockView() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(0xFF040807);
        v.setClickable(true);
        TextView t = new TextView(this);
        t.setText("Shadow Coin is locked");
        t.setTextColor(0xFFE6F2F0);
        t.setTextSize(20);
        t.setGravity(Gravity.CENTER);
        v.addView(t);
        Button b = new Button(this);
        b.setText("Unlock");
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 40;
        b.setLayoutParams(lp);
        b.setOnClickListener(x -> unlockPrompt());
        v.addView(b);
        return v;
    }

    private void lockNow() {
        locked = true;
        lockView.setVisibility(View.VISIBLE);
        lockView.post(this::unlockPrompt);
    }

    private void unlockPrompt() {
        authenticate("Unlock Shadow Coin", () -> { locked = false; lockView.setVisibility(View.GONE); runInstall(); }, null);
    }

    /** Fingerprint/face with the phone PIN as backup. Runs ok on success, fail on cancel/error. */
    private void authenticate(String title, Runnable ok, Runnable fail) {
        if (authing) return;
        if (!lockAvailable()) { if (ok != null) ok.run(); return; } // phone has no screen lock: nothing to check against
        authing = true;
        afterAuth = ok; afterAuthFail = fail;
        if (Build.VERSION.SDK_INT >= 28) {
            BiometricPrompt.Builder bp = new BiometricPrompt.Builder(this).setTitle(title);
            if (Build.VERSION.SDK_INT >= 30) {
                bp.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else if (Build.VERSION.SDK_INT == 29) {
                bp.setDeviceCredentialAllowed(true);
            } else {
                bp.setNegativeButton("Use PIN", getMainExecutor(), (d, w) -> { authing = false; keyguardPrompt(title); });
            }
            try {
                bp.build().authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { authDone(true); }
                    @Override public void onAuthenticationError(int code, CharSequence msg) {
                        // Android 9 with no fingerprint enrolled: fall back to the phone PIN
                        if (Build.VERSION.SDK_INT == 28 && code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) { authing = false; keyguardPrompt(title); return; }
                        authDone(false);
                    }
                });
                return;
            } catch (Exception e) { authing = false; }
        }
        keyguardPrompt(title);
    }

    @SuppressWarnings("deprecation")
    private void keyguardPrompt(String title) {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        Intent i = km == null ? null : km.createConfirmDeviceCredentialIntent(title, "");
        if (i == null) { authDone(true); return; }
        authing = true;
        startActivityForResult(i, REQ_KEYGUARD);
    }

    private void authDone(boolean ok) {
        authing = false;
        Runnable r = ok ? afterAuth : afterAuthFail;
        afterAuth = null; afterAuthFail = null;
        if (r != null) r.run();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_KEYGUARD) { authDone(res == RESULT_OK); return; }
        if (req == REQ_BACKUP) {
            String json = pendingBackup; pendingBackup = null;
            boolean ok = false; String msg = "Backup cancelled";
            if (res == RESULT_OK && data != null && data.getData() != null && json != null) {
                try (OutputStream o = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    o.write(json.getBytes(StandardCharsets.UTF_8)); ok = true; msg = "Backup saved";
                } catch (Exception e) { msg = "Couldn't save the backup"; }
            }
            js("window.__backup && window.__backup(" + ok + "," + JSONObject.quote(msg) + ")");
            return;
        }
        if (req == REQ_IMAGE) {
            String url = null;
            if (res == RESULT_OK && data != null && data.getData() != null) {
                try { url = squareImage(data.getData(), 256); } catch (Exception e) { url = null; }
            }
            js("window.__image && window.__image(" + (url == null ? "null" : JSONObject.quote(url)) + ")");
            return;
        }
        if (req == REQ_MOVE) {
            if (res != RESULT_OK || data == null || data.getData() == null) { js("window.__move && window.__move(null,\"cancel\")"); return; }
            String text = null;
            try { text = newestBackupIn(data.getData()); } catch (Exception e) { text = null; }
            js("window.__move && window.__move(" + (text == null ? "null,\"none\"" : JSONObject.quote(text) + ",\"ok\"") + ")");
            return;
        }
        if (req == REQ_RESTORE) {
            String text = null;
            if (res == RESULT_OK && data != null && data.getData() != null) {
                try (InputStream in = getContentResolver().openInputStream(data.getData())) { text = readAll(in); }
                catch (Exception e) { text = null; }
            }
            js("window.__restore && window.__restore(" + (text == null ? "null" : JSONObject.quote(text)) + ")");
        }
    }

    /** The newest Shadow Coin backup file in a folder the person just allowed, or null if there isn't one. */
    private String newestBackupIn(Uri tree) throws Exception {
        Uri kids = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree));
        String id = null; long newest = -1;
        try (android.database.Cursor c = getContentResolver().query(kids, new String[]{"document_id", "_display_name", "last_modified"}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String n = c.getString(1);
                if (n == null || !n.startsWith("ShadowCoin") || !n.contains(".json") || c.getLong(2) <= newest) continue;
                newest = c.getLong(2); id = c.getString(0);
            }
        }
        if (id == null) return null;
        try (InputStream in = getContentResolver().openInputStream(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))) { return readAll(in); }
    }

    /** Loads a picked image, crops it to a centered square and returns it as a small PNG data URL. */
    private String squareImage(Uri uri, int size) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        int sample = 1;
        while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= size) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap src;
        try (InputStream in = getContentResolver().openInputStream(uri)) { src = BitmapFactory.decodeStream(in, null, o2); }
        if (src == null) throw new Exception("not an image");
        int side = Math.min(src.getWidth(), src.getHeight());
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Rect from = new Rect((src.getWidth() - side) / 2, (src.getHeight() - side) / 2, (src.getWidth() + side) / 2, (src.getHeight() + side) / 2);
        new Canvas(out).drawBitmap(src, from, new Rect(0, 0, size, size), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        out.compress(Bitmap.CompressFormat.PNG, 100, bo);
        return "data:image/png;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
    }

    private void js(String code) { runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); }); }

    /* ---------- launcher icon choice (activity-aliases in the manifest) ---------- */
    /** Android closes the app when the icon it was opened with is switched off, so only remember the choice here. */
    private void chooseIcon(String name) {
        boolean known = false;
        for (String n : ICONS) if (n.equals(name)) known = true;
        if (known) getSharedPreferences("billtrack", MODE_PRIVATE).edit().putString("icon", name).commit();
    }

    /**
     * Makes the launcher icon match the chosen one. Runs every time the app goes to the background and compares with what
     * Android really has, so a switch that got cut off (app closed, update, restored settings) fixes itself next time.
     */
    private void applyPendingIcon() {
        String name = getSharedPreferences("billtrack", MODE_PRIVATE).getString("icon", "teal");
        boolean wrong = false;
        for (String n : ICONS) if (iconOn(n) != n.equals(name)) wrong = true;
        if (!wrong) return;
        PackageManager pm = getPackageManager();
        try {
            if (Build.VERSION.SDK_INT >= 33) {   // all in one step: the app can't be closed halfway, and the home screen hears about it once
                java.util.List<PackageManager.ComponentEnabledSetting> all = new java.util.ArrayList<>();
                for (String n : ICONS) all.add(new PackageManager.ComponentEnabledSetting(iconName(n), iconState(n.equals(name)), PackageManager.DONT_KILL_APP));
                pm.setComponentEnabledSettings(all);
                return;
            }
        } catch (Exception ignored) {}
        // older Android: enable the new one first so the app always has a launcher entry
        if (!iconOn(name)) pm.setComponentEnabledSetting(iconName(name), iconState(true), PackageManager.DONT_KILL_APP);
        for (String n : ICONS) if (!n.equals(name) && iconOn(n)) pm.setComponentEnabledSetting(iconName(n), iconState(false), PackageManager.DONT_KILL_APP);
    }

    private ComponentName iconName(String n) { return new ComponentName(this, "com.shadow.billtrack.Icon_" + n); }

    private static int iconState(boolean on) { return on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED; }

    private boolean iconOn(String n) {
        int now = getPackageManager().getComponentEnabledSetting(iconName(n));
        return now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || (now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && "teal".equals(n)); // teal is the manifest default
    }

    /** True while a screen the app opened itself (file or image picker, phone PIN) is in front. */
    @Override
    @SuppressWarnings("deprecation")
    public void startActivityForResult(Intent i, int code, Bundle opts) {
        if (code >= 0) ownScreen = true;
        super.startActivityForResult(i, code, opts);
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

        /** New-bill alerts from other apps and texts, on or off */
        @JavascriptInterface
        public void setBillAlerts(boolean on) { ChimeListener.setBills(ctx, on); }

        /** Opens a web link (e.g. the donation page) in the phone's browser */
        @JavascriptInterface
        public void openUrl(String url) {
            if (url == null || !url.startsWith("https://")) return;
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { ctx.startActivity(i); } catch (Exception ignored) {}
        }

        /** The page says whether it's waiting for a SimpleFIN token (bank not linked yet). */
        @JavascriptInterface
        public void wantToken(boolean want) { wantToken = want; }

        /** Paste button: read the clipboard on the UI thread (the app is in front when tapped). */
        @JavascriptInterface
        public String readClip() {
            final String[] out = {""};
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    String t = cm == null ? null : clipText(cm);
                    if (t != null) out[0] = t;
                } catch (Exception ignored) {}
                done.countDown();
            });
            try { done.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            return out[0];
        }

        /* ---------- self-update (window.__upd gets the events) ---------- */
        @JavascriptInterface
        public String appVersion() { return Updater.currentName(ctx); }

        /** false in the Google Play version, which Play keeps updated */
        @JavascriptInterface
        public boolean selfUpdate() { return BuildConfig.SELF_UPDATE; }

        /** true on Google's own test lab phones, which try every app sent to Google Play. They aren't users, so they aren't counted. */
        @JavascriptInterface
        public boolean googleTestPhone() {
            try { return "true".equals(Settings.System.getString(ctx.getContentResolver(), "firebase.test.lab")); }
            catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public void updateGoBack(String url) { if (BuildConfig.SELF_UPDATE) Updater.goBack(ctx, url, MainActivity.this::sendUpdate); }

        @JavascriptInterface
        public void updateCheck() { if (BuildConfig.SELF_UPDATE) Updater.check(ctx, MainActivity.this::sendUpdate); }

        @JavascriptInterface
        public void updateInstall(String url, int code) { if (BuildConfig.SELF_UPDATE) Updater.download(ctx, url, code, MainActivity.this::sendUpdate); }

        /** "Later" / "Not now": don't ask about this version again; ask with the next one (at most weekly). */
        @JavascriptInterface
        public void updateDecline(int code) { Updater.decline(ctx, code); }

        @JavascriptInterface
        public boolean updateMayAsk(int code) { return Updater.mayAsk(ctx, code); }

        @JavascriptInterface
        public void setAutoUpdate(boolean on) { Updater.setAuto(ctx, on); }

        @JavascriptInterface
        public boolean canInstall() { return Updater.canInstall(ctx); }

        @JavascriptInterface
        public void openInstallPermission() { Updater.openInstallPermission(ctx); }

        /* ---------- app lock ---------- */
        @JavascriptInterface
        public boolean lockAvailable() { return MainActivity.this.lockAvailable(); }

        @JavascriptInterface
        public boolean lockOn() { return MainActivity.lockOn(ctx); }

        /** Turning the lock on or off asks for the fingerprint/PIN first. Answers via window.__lock(on, msg). */
        @JavascriptInterface
        public void setLock(final boolean on) {
            runOnUiThread(() -> {
                if (on && !MainActivity.this.lockAvailable()) { js("window.__lock && window.__lock(false," + JSONObject.quote("Set a screen lock (PIN, pattern or fingerprint) on your phone first.") + ")"); return; }
                authenticate(on ? "Turn on app lock" : "Turn off app lock", () -> {
                    ctx.getSharedPreferences("billtrack", MODE_PRIVATE).edit().putBoolean("lock", on).apply();
                    js("window.__lock && window.__lock(" + on + "," + JSONObject.quote(on ? "App lock on" : "App lock off") + ")");
                }, () -> js("window.__lock && window.__lock(" + MainActivity.lockOn(ctx) + ",\"\")"));
            });
        }

        /* ---------- catch-up reminder ---------- */
        @JavascriptInterface
        public String betaInfo() { return Beta.saved(ctx); }

        @JavascriptInterface
        public void betaCheck() { new Thread(() -> { Beta.check(ctx, false); js("window.__beta && window.__beta()"); }).start(); }

        @JavascriptInterface
        public void betaTold(String id) { Beta.told(ctx, id); }

        @JavascriptInterface
        public void notifyNow(String title, String text) {
            Reminders.show(ctx, 500 + (int) (Math.abs((long) (title + text).hashCode()) % 400), title, text);
        }

        /* ---------- backup & restore ---------- */
        /** Lets the user pick where to save a backup file (Answers via window.__backup(ok, msg)). */
        @JavascriptInterface
        public void backupSave(String name, String json) {
            pendingBackup = json;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, name);
            runOnUiThread(() -> {
                try { startActivityForResult(i, REQ_BACKUP); }
                catch (Exception e) { pendingBackup = null; js("window.__backup && window.__backup(false,\"Couldn't open the file picker\")"); }
            });
        }

        /** Weekly automatic backup to Downloads/ShadowCoin. Returns the folder, or "" if it failed. */
        @JavascriptInterface
        public String backupAuto(String name, String json) {
            try { return Backup.writeDownloads(ctx, name, json); } catch (Exception e) { return ""; }
        }

        /** Opens the file picker to restore a backup (answers via window.__restore(text)). */
        @JavascriptInterface
        public void restorePick() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            runOnUiThread(() -> { try { startActivityForResult(i, REQ_RESTORE); } catch (Exception ignored) {} });
        }

        /** Moving over from another copy of the app: opens the folder picker at Downloads/ShadowCoin, where its backups are.
         *  Once the person allows the folder, the newest backup in it is found for them (answers via window.__move(text, why)). */
        @JavascriptInterface
        public void movePick() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, android.provider.DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:Download/ShadowCoin"));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnUiThread(() -> {
                try { startActivityForResult(i, REQ_MOVE); }
                catch (Exception e) { js("window.__move && window.__move(null,\"nopicker\")"); }
            });
        }

        /* ---------- barcode scanner (grocery calculator). Answers via window.__scan(code or null, error) ---------- */
        @JavascriptInterface
        public void scanBarcode() {
            runOnUiThread(() -> {
                try {
                    com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions opts =
                            new com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
                                    .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_UPC_A,
                                            com.google.mlkit.vision.barcode.common.Barcode.FORMAT_UPC_E,
                                            com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_13,
                                            com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_8)
                                    .enableAutoZoom()
                                    .build();
                    com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(MainActivity.this, opts).startScan()
                            .addOnSuccessListener(b -> js("window.__scan && window.__scan(" + JSONObject.quote(String.valueOf(b.getRawValue())) + ",\"\")"))
                            .addOnCanceledListener(() -> js("window.__scan && window.__scan(null,\"\")"))
                            .addOnFailureListener(e -> js("window.__scan && window.__scan(null," + JSONObject.quote("The scanner isn't available on this phone (it needs Google Play services). Type the price instead.") + ")"));
                } catch (Throwable t) {
                    js("window.__scan && window.__scan(null," + JSONObject.quote("The scanner couldn't start. Type the price instead.") + ")");
                }
            });
        }

        /* ---------- custom image: in-app logo + home-screen shortcut ---------- */
        @JavascriptInterface
        public void pickImage() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            runOnUiThread(() -> { try { startActivityForResult(i, REQ_IMAGE); } catch (Exception ignored) {} });
        }

        @JavascriptInterface
        public boolean canPinShortcut() {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            return sm != null && sm.isRequestPinShortcutSupported();
        }

        /** Asks the launcher to add a Shadow Coin shortcut that uses the given image as its icon. */
        @JavascriptInterface
        public boolean pinShortcut(String dataUrl) {
            try {
                ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
                if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
                byte[] png = Base64.decode(dataUrl.substring(dataUrl.indexOf(',') + 1), Base64.DEFAULT);
                Bitmap img = BitmapFactory.decodeByteArray(png, 0, png.length);
                // adaptive icons are masked to a circle/squircle: put the picture in the safe middle area
                Bitmap canvasBmp = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(canvasBmp);
                c.drawColor(0xFF040807);
                c.drawBitmap(img, null, new Rect(72, 72, 360, 360), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                Intent open = new Intent(Intent.ACTION_MAIN, null, ctx, MainActivity.class);
                ShortcutInfo info = new ShortcutInfo.Builder(ctx, "custom-" + System.currentTimeMillis())
                        .setShortLabel("Shadow Coin")
                        .setIcon(Icon.createWithAdaptiveBitmap(canvasBmp))
                        .setIntent(open)
                        .build();
                return sm.requestPinShortcut(info, null);
            } catch (Exception e) { return false; }
        }

        /* ---------- launcher icon ---------- */
        @JavascriptInterface
        public String getIcon() { return ctx.getSharedPreferences("billtrack", MODE_PRIVATE).getString("icon", "teal"); }

        /** The icon Android really has switched on (the home screen can lag behind this, mostly on Samsung phones) */
        @JavascriptInterface
        public String iconNow() {
            StringBuilder b = new StringBuilder();
            for (String n : ICONS) if (iconOn(n)) b.append(b.length() > 0 ? "," : "").append(n);
            return b.toString();
        }

        @JavascriptInterface
        public void setIcon(String name) { runOnUiThread(() -> chooseIcon(name)); }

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

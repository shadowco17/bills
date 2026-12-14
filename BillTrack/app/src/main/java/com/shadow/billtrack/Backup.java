package com.shadow.billtrack;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Writes the weekly automatic backup to Downloads/ShadowCoin (kept even if the app is uninstalled). */
final class Backup {
    static final String FOLDER = "ShadowCoin";
    private Backup() {}

    /** Writes (or overwrites) a file in Downloads/ShadowCoin. Returns a short place name, or throws. */
    static String writeDownloads(Context ctx, String name, String text) throws Exception {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            Uri col = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            String rel = Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "/";
            Uri uri = null;
            try (Cursor c = cr.query(col, new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                    new String[]{name, rel}, null)) {
                if (c != null && c.moveToFirst()) uri = Uri.withAppendedPath(col, String.valueOf(c.getLong(0)));
            } catch (Exception ignored) {}
            if (uri == null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                v.put(MediaStore.Downloads.RELATIVE_PATH, rel);
                uri = cr.insert(col, v);
            }
            if (uri == null) throw new Exception("Couldn't create the backup file.");
            try (OutputStream o = cr.openOutputStream(uri, "wt")) {
                if (o == null) throw new Exception("Couldn't open the backup file.");
                o.write(data);
            }
            return "Downloads/" + FOLDER;
        }
        // Android 8-9: app folder on the phone storage (no extra permission needed)
        File dir = new File(ctx.getExternalFilesDir(null), FOLDER);
        if (!dir.exists()) dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name))) { o.write(data); }
        return "Android/data/" + ctx.getPackageName() + "/files/" + FOLDER;
    }
}

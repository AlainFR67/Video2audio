package com.alainfr67.video2audio;

import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class AndroidBridge {

    private final Context context;

    public AndroidBridge(Context context) {
        this.context = context.getApplicationContext();
    }

    @JavascriptInterface
    public String ping() {
        return "pont-OK";
    }

    @JavascriptInterface
    public String readClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(context);
                return t == null ? "" : t.toString();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    @JavascriptInterface
    public String saveFile(String filename, String base64) {
        try {
            byte[] data = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
            String safe = (filename == null || filename.isEmpty()) ? "audio" : filename;
            return writeToDownloads(context, safe, data);
        } catch (Exception e) {
            return "ERREUR: " + e;
        }
    }

    public static String saveFromUrl(Context context, String url) {
        try {
            String u = (url == null) ? "" : url.trim();
            if (u.startsWith("/")) {
                u = "http://127.0.0.1:5000" + u;
            }
            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                return "ERREUR: URL non reconnue: " + u;
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(u).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(120000);
            String disposition = conn.getHeaderField("Content-Disposition");
            String mime = conn.getContentType();
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[65536];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            in.close();
            String name = URLUtil.guessFileName(url, disposition, mime);
            return writeToDownloads(context, name, buf.toByteArray());
        } catch (Exception e) {
            return "ERREUR: " + e;
        }
    }

    private static String writeToDownloads(Context context, String filename, byte[] data) {
        try {
            String safe = (filename == null || filename.isEmpty()) ? "audio" : filename;
            safe = safe.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                values.put(MediaStore.Downloads.MIME_TYPE, mimetypeFor(safe));
                Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                OutputStream out = context.getContentResolver().openOutputStream(uri);
                out.write(data);
                out.close();
                return "T\u00e9l\u00e9chargements/" + safe;
            } else {
                File dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
                File f = new File(dir, safe);
                FileOutputStream out = new FileOutputStream(f);
                out.write(data);
                out.close();
                return f.getAbsolutePath();
            }
        } catch (Exception e) {
            return "ERREUR: " + e;
        }
    }

    private static String mimetypeFor(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".ogg")) return "audio/ogg";
        if (n.endsWith(".flac")) return "audio/flac";
        return "application/octet-stream";
    }
}

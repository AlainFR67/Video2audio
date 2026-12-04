package com.alainfr67.video2audio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {

    private static final String URL = "http://127.0.0.1:5000/";
    private WebView webView;
    private ProgressBar loader;
    private ScrollView errorBox;
    private TextView errorText;
    private Thread serverThread;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        loader = findViewById(R.id.loader);
        errorBox = findViewById(R.id.errorBox);
        errorText = findViewById(R.id.loadError);

        webView = findViewById(R.id.webview);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                loader.setVisibility(View.GONE);
                errorBox.setVisibility(View.GONE);
            }
        });

        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(this));
        }

        serverThread = new Thread(() -> {
            String failure = null;
            try {
                PyObject launcher = Python.getInstance().getModule("launcher");
                launcher.callAttr("main", this);
            } catch (Exception e) {
                failure = e.toString();
            }
            if (failure != null) {
                final String f = failure;
                runOnUiThread(() -> showError("Démarrage Python:\n" + f + "\n\n" + readDiagFile("startup_error.txt")));
            }
        });
        serverThread.start();

        waitForServerAndLoad();
    }

    public class AndroidBridge {
        @JavascriptInterface
        public String readClipboard() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(getApplicationContext());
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
                String safe = filename == null ? "audio" : filename.replaceAll("[\\\\/:*?\"<>|]", "_");
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                    values.put(MediaStore.Downloads.MIME_TYPE, mimetypeFor(safe));
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    out.write(data);
                    out.close();
                    return "Téléchargements/" + safe;
                } else {
                    File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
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

    private String readDiagFile(String name) {
        try {
            File f = new File(getFilesDir(), name);
            if (f.exists()) {
                byte[] data = new byte[(int) Math.min(f.length(), 20000)];
                FileInputStream in = new FileInputStream(f);
                int n = in.read(data);
                in.close();
                return name + ":\n" + new String(data, 0, Math.max(n, 0));
            }
            return name + ": absent";
        } catch (Exception e) {
            return name + ": illisible (" + e + ")";
        }
    }

    private void waitForServerAndLoad() {
        new Thread(() -> {
            for (int i = 0; i < 150; i++) {
                if (isServerUp()) {
                    runOnUiThread(() -> {
                        webView.setVisibility(View.VISIBLE);
                        webView.loadUrl(URL + "?v=4");
                    });
                    return;
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
            runOnUiThread(() -> showError(
                    "Le serveur local n'a pas démarré après 30 s.\n\n" + readDiagFile("startup_log.txt")
                            + "\n\n" + readDiagFile("startup_error.txt")));
        }).start();
    }

    private boolean isServerUp() {
        try {
            java.net.Socket s = new java.net.Socket();
            s.connect(new java.net.InetSocketAddress("127.0.0.1", 5000), 500);
            s.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void showError(String message) {
        loader.setVisibility(View.GONE);
        errorBox.setVisibility(View.VISIBLE);
        errorText.setText("Erreur de démarrage\n\n" + message);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView.getVisibility() == View.VISIBLE && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}

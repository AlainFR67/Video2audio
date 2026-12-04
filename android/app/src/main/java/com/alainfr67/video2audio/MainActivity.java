package com.alainfr67.video2audio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import java.io.File;

public class MainActivity extends Activity {

    private static final String URL = "http://127.0.0.1:5000/";
    private WebView webView;
    private ProgressBar loader;
    private ScrollView errorBox;
    private TextView errorText;
    private Thread serverThread;
    private boolean loaded = false;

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
        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            try {
                android.app.DownloadManager.Request request =
                        new android.app.DownloadManager.Request(android.net.Uri.parse(url));
                String name = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimetype);
                request.setTitle(name);
                request.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name);
                android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                dm.enqueue(request);
            } catch (Exception ignored) {
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                loaded = true;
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

    private String readDiagFile(String name) {
        try {
            File f = new File(getFilesDir(), name);
            if (f.exists()) {
                byte[] data = new byte[(int) Math.min(f.length(), 20000)];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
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
                        webView.loadUrl(URL);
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

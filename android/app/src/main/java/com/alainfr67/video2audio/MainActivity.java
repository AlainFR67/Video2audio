package com.alainfr67.video2audio;

import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.Context;
import android.os.Environment;
import android.webkit.URLUtil;
import android.widget.Toast;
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
import java.io.FileInputStream;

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
        webView.addJavascriptInterface(new AndroidBridge(this), "AndroidBridge");
        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            try {
                String name = URLUtil.guessFileName(url, contentDisposition, mimetype);
                DownloadManager.Request req = new DownloadManager.Request(android.net.Uri.parse(url));
                req.setTitle(name);
                req.setDescription("Video2Audio");
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                dm.enqueue(req);
                Toast.makeText(this, "Enregistr\u00e9 dans T\u00e9l\u00e9chargements/" + name, Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Erreur t\u00e9l\u00e9chargement : " + e, Toast.LENGTH_LONG).show();
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                loader.setVisibility(View.GONE);
                errorBox.setVisibility(View.GONE);
                view.evaluateJavascript(
                    "((window.AndroidBridge && window.AndroidBridge.ping) ? 'OK' : 'ABSENT')",
                    value -> {
                        String bridge = (value == null) ? "?" : value.replace("\"", "");
                        String js =
                            "(function(){var b=document.createElement('div');" +
                            "b.style.cssText='position:fixed;top:0;left:0;right:0;z-index:99999;" +
                            "background:#1d2333;color:#fff;font-size:12px;padding:5px 8px;" +
                            "text-align:center;font-family:sans-serif';" +
                            "b.textContent='Video2Audio v1.0.5 \u00b7 pont natif: " + bridge + "';" +
                            "document.body.appendChild(b);})()";
                        view.evaluateJavascript(js, null);
                    });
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
                        webView.loadUrl(URL + "?v=6");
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

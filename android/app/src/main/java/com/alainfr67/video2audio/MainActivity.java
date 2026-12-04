package com.alainfr67.video2audio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

public class MainActivity extends Activity {

    private static final String URL = "http://127.0.0.1:5000/";
    private WebView webView;
    private ProgressBar loader;
    private TextView loadError;
    private View contentView;
    private Thread serverThread;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        contentView = findViewById(R.id.content);
        loader = findViewById(R.id.loader);
        loadError = findViewById(R.id.loadError);

        webView = findViewById(R.id.webview);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                loader.setVisibility(View.GONE);
            }
        });

        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(this));
        }

        serverThread = new Thread(() -> {
            try {
                PyObject launcher = Python.getInstance().getModule("launcher");
                launcher.callAttr("main", this);
            } catch (Exception e) {
                runOnUiThread(() -> showError(e.toString()));
            }
        });
        serverThread.start();

        waitForServerAndLoad();
    }

    private void waitForServerAndLoad() {
        new Thread(() -> {
            for (int i = 0; i < 150; i++) {
                if (isServerUp()) {
                    runOnUiThread(() -> {
                        contentView.setVisibility(View.VISIBLE);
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
            runOnUiThread(() -> showError("Le serveur local n'a pas démarré."));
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
        loadError.setVisibility(View.VISIBLE);
        loadError.setText("Erreur de démarrage : " + message);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}

package com.alainfr67.video2audio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import java.io.File;
import java.io.FileInputStream;

public class MainActivity extends Activity {

    private static final String URL = "http://127.0.0.1:8471/";
    private WebView webView;
    private ProgressBar loader;
    private ScrollView errorBox;
    private TextView errorText;
    private Thread serverThread;
    private AndroidBridge bridge;
    private android.widget.Button nativePaste;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        loader = findViewById(R.id.loader);
        errorBox = findViewById(R.id.errorBox);
        errorText = findViewById(R.id.loadError);

        bridge = new AndroidBridge(this);
        nativePaste = findViewById(R.id.nativePaste);
        nativePaste.setOnClickListener(v -> pasteFromClipboard());

        webView = findViewById(R.id.webview);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.addJavascriptInterface(bridge, "AndroidBridge");
        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            if (url != null && url.startsWith("v2a://paste")) {
                pasteFromClipboard();
                return;
            }
            if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                Toast.makeText(this, "Action interne ignor\u00e9e: " + url, Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, "T\u00e9l\u00e9chargement en cours\u2026", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                final String res = AndroidBridge.saveFromUrl(getApplicationContext(), url);
                runOnUiThread(() -> {
                    if (res.startsWith("ERREUR")) {
                        Toast.makeText(this, "Erreur : " + res, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "Enregistr\u00e9 dans " + res, Toast.LENGTH_LONG).show();
                    }
                });
            }).start();
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && url.startsWith("v2a://paste")) {
                    pasteFromClipboard();
                    return true;
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                loader.setVisibility(View.GONE);
                errorBox.setVisibility(View.GONE);
                view.evaluateJavascript(
                    "((window.AndroidBridge && window.AndroidBridge.ping) ? 'OK' : 'ABSENT')",
                    value -> {
                        String state = (value == null) ? "?" : value.replace("\"", "");
                        String js =
                            "(function(){var old=document.getElementById('v2a-banner');" +
                            "if(old)old.remove();var b=document.createElement('div');" +
                            "b.id='v2a-banner';" +
                            "b.style.cssText='position:fixed;top:0;left:0;right:0;z-index:99999;" +
                            "background:#1d2333;color:#fff;font-size:12px;padding:5px 8px;" +
                            "text-align:center;font-family:sans-serif';" +
                            "b.textContent='Video2Audio v1.1.5 \u00b7 pont natif: " + state + "';" +
                            "document.body.appendChild(b);" +
                            "fetch('/diag').then(function(r){return r.json();})" +
                            ".then(function(d){b.textContent=b.textContent+" +
                            "' \u00b7 ffmpeg: '+(d.ffmpeg_ok?'OK':'\u00c9CHEC');}).catch(function(){});})()";
                        view.evaluateJavascript(js, null);
                    });
                String guard =
                    "(function(){document.addEventListener('click',function(e){" +
                    "var t=e.target;if(t&&t.closest&&t.closest('#pasteBtn')){" +
                    "e.preventDefault();e.stopPropagation();location.href='v2a://paste';}" +
                    "},true);})()";
                view.evaluateJavascript(guard, null);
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
                runOnUiThread(() -> showError("D\u00e9marrage Python:\n" + f + "\n\n" + readDiagFile("startup_error.txt")));
            }
        });
        serverThread.start();

        waitForServerAndLoad();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_paste) {
            pasteFromClipboard();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void pasteFromClipboard() {
        String text = bridge.readClipboard();
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "Presse-papiers vide", Toast.LENGTH_SHORT).show();
            return;
        }
        String json = org.json.JSONObject.quote(text.trim());
        String js = "(function(){var t=document.getElementById('tabUrl');" +
                "if(t)t.click();var i=document.getElementById('urlInput');" +
                "if(i){i.value=" + json + ";i.dispatchEvent(new Event('input',{bubbles:true}));}})()";
        if (webView.getVisibility() == View.VISIBLE) {
            webView.evaluateJavascript(js, null);
            Toast.makeText(this, "Lien coll\u00e9", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "L'application n'est pas pr\u00eate", Toast.LENGTH_SHORT).show();
        }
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
                        nativePaste.setVisibility(View.VISIBLE);
                        webView.loadUrl(URL + "?v=16");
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
                    "Le serveur local n'a pas d\u00e9marr\u00e9 apr\u00e8s 30 s.\n\n" + readDiagFile("startup_log.txt")
                            + "\n\n" + readDiagFile("startup_error.txt")));
        }).start();
    }

    private boolean isServerUp() {
        try {
            java.net.Socket s = new java.net.Socket();
            s.connect(new java.net.InetSocketAddress("127.0.0.1", 8471), 500);
            s.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void showError(String message) {
        loader.setVisibility(View.GONE);
        errorBox.setVisibility(View.VISIBLE);
        errorText.setText("Erreur de d\u00e9marrage\n\n" + message);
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

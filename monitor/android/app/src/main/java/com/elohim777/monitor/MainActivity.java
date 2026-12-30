package com.elohim777.monitor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    private WebView view;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private FrameLayout full;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        view = new WebView(this);
        setContentView(view);
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setTextZoom(100);
        settings.setSupportZoom(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(view, true);
        if (Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
        view.setWebChromeClient(new Chrome());
        view.addJavascriptInterface(new Bridge(), "Android");
        view.setWebViewClient(new WebViewClient() {
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView webView, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null || !"appassets.androidplatform.net".equals(uri.getHost())) return null;
                String path = uri.getPath();
                if (path == null) return null;
                if (path.startsWith("/")) path = path.substring(1);
                if (path.contains("..") || !path.startsWith("www/")) return null;
                try {
                    return new android.webkit.WebResourceResponse(mime(path), "utf-8", getAssets().open(path));
                } catch (Exception ignored) {
                    return null;
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView webView, WebResourceRequest request) {
                if (request != null && !request.isForMainFrame()) return false;
                Uri uri = request == null ? null : request.getUrl();
                if (uri == null) return true;
                String host = uri.getHost() == null ? "" : uri.getHost();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();
                if ("appassets.androidplatform.net".equals(host)) return false;
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                    return true;
                }
                return true;
            }
        });
        view.loadUrl("https://appassets.androidplatform.net/www/index.html");
    }

    private static String mime(String path) {
        if (path.endsWith(".css")) return "text/css";
        if (path.endsWith(".js")) return "text/javascript";
        if (path.endsWith(".svg")) return "image/svg+xml";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".json")) return "application/json";
        return "text/html";
    }

    private void notifyPager(String title, String link) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
        }
        String last = getSharedPreferences("elohim", MODE_PRIVATE).getString("pagerNotified", "");
        if (link == null || link.isEmpty() || link.equals(last)) return;
        getSharedPreferences("elohim", MODE_PRIVATE).edit().putString("pagerNotified", link).apply();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        String channel = "pager";
        if (nm.getNotificationChannel(channel) == null) {
            NotificationChannel created = new NotificationChannel(channel, "Pager", NotificationManager.IMPORTANCE_DEFAULT);
            created.setDescription("World-changing headlines");
            nm.createNotificationChannel(created);
        }
        Notification note = new Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Elohim pager")
                .setContentText(title == null ? "" : title)
                .setAutoCancel(true)
                .build();
        nm.notify(777, note);
    }

    private class Chrome extends WebChromeClient {
        @Override
        public void onShowCustomView(View shown, CustomViewCallback callback) {
            if (customView != null) {
                callback.onCustomViewHidden();
                return;
            }
            customView = shown;
            customCallback = callback;
            full = new FrameLayout(MainActivity.this);
            full.setBackgroundColor(0xFF000000);
            full.addView(shown, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            setContentView(full);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        @Override
        public void onHideCustomView() {
            if (customView == null) return;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            setContentView(view);
            full = null;
            customView = null;
            if (customCallback != null) customCallback.onCustomViewHidden();
            customCallback = null;
        }
    }

    private boolean leaveFullScreen() {
        if (customView == null) return false;
        view.getWebChromeClient().onHideCustomView();
        return true;
    }
    private class Bridge {
        @JavascriptInterface
        public void pager(String title, String link) {
            String safeTitle = title == null ? "" : title;
            String safeLink = link == null ? "" : link;
            runOnUiThread(() -> {
                getSharedPreferences("elohim", MODE_PRIVATE).edit()
                        .putString("pagerTitle", safeTitle)
                        .putString("pagerLink", safeLink)
                        .apply();
                PagerWidget.push(MainActivity.this);
                notifyPager(safeTitle, safeLink);
            });
        }

        @JavascriptInterface
        public void net(String url, String token) {
            new Thread(() -> {
                String body = "";
                String err = "";
                HttpURLConnection conn = null;
                try {
                    if (!allowed(url)) throw new IllegalArgumentException("blocked");
                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "ElohimMonitor/1.8");
                    conn.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml, application/json, */*");
                    int code = conn.getResponseCode();
                    InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                    if (code < 200 || code >= 300) err = String.valueOf(code);
                    else if (in != null) {
                        ByteArrayOutputStream buf = new ByteArrayOutputStream();
                        byte[] chunk = new byte[8192];
                        int n;
                        int cap = 500000;
                        while ((n = in.read(chunk)) != -1 && buf.size() < cap) buf.write(chunk, 0, n);
                        body = buf.toString("UTF-8");
                    }
                } catch (Exception ignored) {
                    err = "fail";
                } finally {
                    if (conn != null) conn.disconnect();
                }
                String js = "window.__net&&window.__net(" + JSONObject.quote(token == null ? "" : token) + ","
                        + JSONObject.quote(body) + "," + JSONObject.quote(err) + ")";
                runOnUiThread(() -> view.evaluateJavascript(js, null));
            }).start();
        }
    }

    private static boolean allowed(String raw) {
        if (raw == null) return false;
        Uri uri = Uri.parse(raw);
        if (uri == null || !"https".equals(uri.getScheme())) return false;
        String host = uri.getHost();
        if (host == null) return false;
        String[] hosts = new String[]{
                "feeds.bbci.co.uk", "www.aljazeera.com", "news.google.com",
                "www.theguardian.com", "rss.nytimes.com", "www.france24.com",
                "feeds.skynews.com", "rss.dw.com", "news.un.org",
                "www.twz.com", "www.defensenews.com", "www.defenseone.com",
                "www.oryxspioenkop.com", "api.rss2json.com", "earthquake.usgs.gov",
                "www.gdacs.org", "www.longwarjournal.org", "foreignpolicy.com"
        };
        for (String item : hosts) if (item.equals(host)) return true;
        return false;
    }

    @Override
    public void onBackPressed() {
        if (leaveFullScreen()) return;
        view.evaluateJavascript("window.monitorBack&&window.monitorBack()", value -> {
            if ("false".equals(value)) moveTaskToBack(true);
        });
    }
}

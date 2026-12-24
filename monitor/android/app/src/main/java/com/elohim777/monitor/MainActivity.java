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
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    private WebView view;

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
        settings.setMediaPlaybackRequiresUserGesture(true);
        if (Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
        view.addJavascriptInterface(new Bridge(), "Android");
        view.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView webView, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();
                if ("file".equals(scheme) || "about".equals(scheme)) return false;
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                    return true;
                }
                return true;
            }
        });
        view.loadUrl("file:///android_asset/www/index.html");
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
        public void playLive(String id) {
            if (id == null || !id.matches("[A-Za-z0-9_-]{6,20}")) return;
            final String safe = id;
            runOnUiThread(() -> view.loadUrl("https://www.youtube-nocookie.com/embed/" + safe + "?autoplay=1&playsinline=1"));
        }
    }

    @Override
    public void onBackPressed() {
        String url = view.getUrl();
        if (url != null && url.contains("youtube")) {
            view.loadUrl("file:///android_asset/www/index.html");
            return;
        }
        view.evaluateJavascript("window.monitorBack&&window.monitorBack()", value -> {
            if ("false".equals(value)) moveTaskToBack(true);
        });
    }
}

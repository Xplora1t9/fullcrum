package com.elohim777.browser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.io.ByteArrayInputStream;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.5359.215 Safari/537.36";
    private static final String[] TRACKERS = {
            "doubleclick.net", "googletagmanager.com", "google-analytics.com", "googleadservices.com",
            "googlesyndication.com", "googletagservices.com", "adservice.google.com", "facebook.net",
            "scorecardresearch.com", "adnxs.com", "amazon-adsystem.com", "hotjar.com", "mixpanel.com",
            "segment.io", "segment.com", "newrelic.com", "clarity.ms", "criteo.com", "criteo.net",
            "pubmatic.com", "rubiconproject.com", "openx.net", "taboola.com", "outbrain.com",
            "quantserve.com", "moatads.com", "ads.yahoo.com", "bat.bing.com"
    };

    private ChromeView chrome;
    private WebView page;
    private final RectF hole = new RectF();
    private volatile int shields = 1;
    private volatile int blocked = 0;
    private volatile boolean popups = false;
    private volatile String pageHost = "";
    private volatile String pendingIntent = "";
    private String mobileUa = "";

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        readIntent(getIntent());

        FrameLayout root = new FrameLayout(this);
        page = new WebView(this);
        chrome = new ChromeView(this);
        root.addView(page, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(chrome, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        WebSettings ps = page.getSettings();
        ps.setJavaScriptEnabled(true);
        ps.setDomStorageEnabled(true);
        ps.setDatabaseEnabled(true);
        ps.setSupportZoom(true);
        ps.setBuiltInZoomControls(true);
        ps.setDisplayZoomControls(false);
        ps.setUseWideViewPort(true);
        ps.setLoadWithOverviewMode(true);
        ps.setMediaPlaybackRequiresUserGesture(true);
        ps.setAllowFileAccess(false);
        ps.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        if (Build.VERSION.SDK_INT >= 26) ps.setSafeBrowsingEnabled(true);
        mobileUa = ps.getUserAgentString();
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(page, false);

        page.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
                if ("http".equals(scheme) || "https".equals(scheme)) return false;
                if ("mailto".equals(scheme) || "tel".equals(scheme) || "intent".equals(scheme)) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (shields == 0 || request.isForMainFrame()) return null;
                String host = request.getUrl().getHost();
                if (host == null) return null;
                host = host.toLowerCase(Locale.US);
                boolean third = pageHost.length() > 0 && !host.equals(pageHost) && !host.endsWith("." + pageHost);
                String path = request.getUrl().getPath() == null ? "" : request.getUrl().getPath().toLowerCase(Locale.US);
                boolean scriptish = path.endsWith(".js") || path.contains("/ads") || path.contains("analytics");
                if (isTracker(host) || (shields == 2 && third && scriptish)) {
                    blocked++;
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                blocked = 0;
                pageHost = hostOf(url);
                tell("window.onNativeProgress&&onNativeProgress(12)");
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                tell("window.onNativeTitle&&onNativeTitle(" + js(view.getTitle()) + "," + js(url) + ")");
                tell("window.onNativeShields&&onNativeShields(" + blocked + ")");
                tell("window.onNativeProgress&&onNativeProgress(100)");
            }
        });
        page.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                tell("window.onNativeProgress&&onNativeProgress(" + newProgress + ")");
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                tell("window.onNativeTitle&&onNativeTitle(" + js(title) + "," + js(view.getUrl()) + ")");
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                if (!popups) return false;
                WebView.HitTestResult hit = view.getHitTestResult();
                if (hit != null && hit.getExtra() != null) tell("window.onNativeOpen&&onNativeOpen(" + js(hit.getExtra()) + ")");
                return false;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, false, false);
            }
        });
        page.setFindListener((activeMatchOrdinal, numberOfMatches, isDoneCounting) ->
                tell("window.onNativeFind&&onNativeFind(" + activeMatchOrdinal + "," + numberOfMatches + ")"));
        page.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> save(url, mimeType));
        page.setVisibility(View.INVISIBLE);

        WebSettings cs = chrome.getSettings();
        cs.setJavaScriptEnabled(true);
        cs.setDomStorageEnabled(true);
        cs.setAllowFileAccess(true);
        cs.setMediaPlaybackRequiresUserGesture(true);
        chrome.setBackgroundColor(Color.TRANSPARENT);
        chrome.addJavascriptInterface(new Bridge(), "Elohim");
        chrome.setWebViewClient(new WebViewClient());
        chrome.loadUrl("file:///android_asset/www/index.html");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readIntent(intent);
        if (pendingIntent.length() > 0) tell("window.onNativeIntent&&onNativeIntent(" + js(pendingIntent) + ")");
    }

    private void readIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        String url = intent.getData().toString();
        if (url.startsWith("http://") || url.startsWith("https://")) pendingIntent = url;
    }

    private void tell(String script) {
        if (chrome == null) return;
        chrome.post(() -> chrome.evaluateJavascript(script, null));
    }

    private static String js(String value) {
        if (value == null) return "\"\"";
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\"";
    }

    private static String hostOf(String url) {
        if (url == null) return "";
        try { return Uri.parse(url).getHost() == null ? "" : Uri.parse(url).getHost(); }
        catch (Exception e) { return ""; }
    }

    private static boolean isTracker(String host) {
        for (String domain : TRACKERS) {
            if (host.equals(domain) || host.endsWith("." + domain)) return true;
        }
        return false;
    }

    private void save(String url, String mime) {
        try {
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            String name = Uri.parse(url).getLastPathSegment();
            if (name == null || name.length() == 0) name = "download";
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            if (mime != null) request.setMimeType(mime);
            manager.enqueue(request);
        } catch (Exception ignored) {}
    }

    @Override
    public void onBackPressed() {
        chrome.evaluateJavascript("window.browserBack&&window.browserBack()", value -> {
            if ("false".equals(value)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    private class ChromeView extends WebView {
        ChromeView(Context context) { super(context); }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (page.getVisibility() == View.VISIBLE && hole.width() > 2f && hole.contains(ev.getX(), ev.getY())) {
                MotionEvent copy = MotionEvent.obtain(ev);
                page.dispatchTouchEvent(copy);
                copy.recycle();
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) page.requestFocus();
                return true;
            }
            return super.dispatchTouchEvent(ev);
        }
    }

    private class Bridge {
        @android.webkit.JavascriptInterface public String ping() { return "1"; }

        @android.webkit.JavascriptInterface public String takeIntent() {
            String url = pendingIntent;
            pendingIntent = "";
            return url == null ? "" : url;
        }

        @android.webkit.JavascriptInterface public void load(String url) {
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return;
            runOnUiThread(() -> page.loadUrl(url));
        }

        @android.webkit.JavascriptInterface public void hidePage(boolean hide) {
            runOnUiThread(() -> page.setVisibility(hide ? View.INVISIBLE : View.VISIBLE));
        }

        @android.webkit.JavascriptInterface public void hole(String spec) {
            if (spec == null) return;
            String[] parts = spec.split(",");
            if (parts.length < 6) return;
            try {
                float l = Float.parseFloat(parts[0]);
                float t = Float.parseFloat(parts[1]);
                float r = Float.parseFloat(parts[2]);
                float b = Float.parseFloat(parts[3]);
                float w = Float.parseFloat(parts[4]);
                float h = Float.parseFloat(parts[5]);
                runOnUiThread(() -> {
                    float sx = w > 1f ? chrome.getWidth() / w : 1f;
                    float sy = h > 1f ? chrome.getHeight() / h : 1f;
                    hole.set(l * sx, t * sy, r * sx, b * sy);
                });
            } catch (NumberFormatException ignored) {}
        }

        @android.webkit.JavascriptInterface public void shields(int mode) { shields = Math.max(0, Math.min(2, mode)); }

        @android.webkit.JavascriptInterface public void javascript(boolean on) {
            runOnUiThread(() -> page.getSettings().setJavaScriptEnabled(on));
        }

        @android.webkit.JavascriptInterface public void desktop(boolean on) {
            runOnUiThread(() -> page.getSettings().setUserAgentString(on ? DESKTOP_UA : mobileUa));
        }

        @android.webkit.JavascriptInterface public void thirdParty(boolean allow) {
            runOnUiThread(() -> CookieManager.getInstance().setAcceptThirdPartyCookies(page, allow));
        }

        @android.webkit.JavascriptInterface public void zoom(int percent) {
            int value = Math.max(50, Math.min(200, percent));
            runOnUiThread(() -> page.getSettings().setTextZoom(value));
        }

        @android.webkit.JavascriptInterface public void find(String query) {
            runOnUiThread(() -> {
                if (query == null || query.length() == 0) page.clearMatches();
                else page.findAllAsync(query);
            });
        }

        @android.webkit.JavascriptInterface public void reader() {
            runOnUiThread(() -> page.evaluateJavascript(
                    "(function(){try{return (document.body&&document.body.innerText||'').slice(0,80000);}catch(e){return ''}})()",
                    value -> tell("window.onNativeReader&&onNativeReader(" + js(page.getTitle()) + "," + (value == null ? "\"\"" : value) + ")")
            ));
        }

        @android.webkit.JavascriptInterface public void printPage() {
            runOnUiThread(() -> {
                PrintManager manager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                if (manager == null) return;
                PrintDocumentAdapter adapter = page.createPrintDocumentAdapter("Elohim");
                manager.print("Elohim", adapter, new PrintAttributes.Builder().build());
            });
        }

        @android.webkit.JavascriptInterface public void download(String url) {
            if (url == null) return;
            runOnUiThread(() -> save(url, null));
        }

        @android.webkit.JavascriptInterface public void clearCookies() {
            runOnUiThread(() -> CookieManager.getInstance().removeAllCookies(null));
        }

        @android.webkit.JavascriptInterface public void popups(boolean allow) { popups = allow; }
    }
}

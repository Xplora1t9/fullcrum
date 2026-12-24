package com.elohim777.unfollow;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Elohim");
        web.loadUrl("file:///android_asset/www/index.html");
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript(
            "(function(){ return !!(window.unfollowBack && window.unfollowBack()); })()",
            value -> {
                if ("false".equals(value)) finish();
            }
        );
    }

    public static class Bridge {
        @JavascriptInterface
        public String request(String method, String url, String token) {
            JSONObject out = new JSONObject();
            HttpURLConnection conn = null;
            try {
                if (url == null || !url.startsWith("https://api.x.com/")) {
                    out.put("status", 0);
                    out.put("error", "Only X is allowed.");
                    return out.toString();
                }
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestMethod(method == null || method.isEmpty() ? "GET" : method);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("Authorization", "Bearer " + (token == null ? "" : token));
                conn.setRequestProperty("Accept", "application/json");
                int status = conn.getResponseCode();
                InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                out.put("status", status);
                out.put("body", read(stream));
                out.put("remaining", header(conn, "x-rate-limit-remaining"));
                out.put("reset", header(conn, "x-rate-limit-reset"));
            } catch (Exception e) {
                try {
                    out.put("status", 0);
                    out.put("error", e.getMessage() == null ? "Network error" : e.getMessage());
                } catch (Exception ignored) {
                    return "{\"status\":0,\"error\":\"Network error\"}";
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
            return out.toString();
        }

        private static Object header(HttpURLConnection conn, String name) {
            String value = conn.getHeaderField(name);
            return value == null ? JSONObject.NULL : value;
        }

        private static String read(InputStream stream) throws Exception {
            if (stream == null) return "";
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) >= 0) sb.append(buf, 0, n);
            reader.close();
            return sb.toString();
        }
    }
}

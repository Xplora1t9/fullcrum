package com.elohim777.player;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String HOST = "app.local";
    private static final int REQ_TREE = 1;
    private static final int REQ_FILES = 2;
    private static final int REQ_NOTIF = 3;
    private static final int REQ_MEDIA = 4;
    private static final int REQ_DELETE = 5;
    private static final int SCAN_CAP = 4000;

    static volatile MainActivity front;
    static volatile String pending;

    private WebView web;
    private ValueCallback<Uri[]> chooserCallback;

    private final List<Uri> files = new ArrayList<>();
    private final List<String> mimes = new ArrayList<>();
    private final Map<String, Integer> indexByDoc = new HashMap<>();
    private Uri pendingDeleteUri;
    private boolean deleteAskedWrite;

    private final Handler ui = new Handler(Looper.getMainLooper());

    static void clock(long pos, long dur, boolean playing) {
        MainActivity a = front;
        if (a == null || a.web == null) return;
        a.ui.post(() -> {
            if (a.web != null) {
                a.web.evaluateJavascript(
                    "window.onNativeClock&&window.onNativeClock(" + pos + "," + dur + "," + playing + ")",
                    null);
            }
        });
    }

    static void command(String cmd) {
        MainActivity a = front;
        if (a == null || a.web == null) {
            pending = cmd;
            return;
        }
        deliver(a, cmd);
    }

    private static void deliver(MainActivity a, String cmd) {
        final String quoted = org.json.JSONObject.quote(cmd);
        a.ui.post(() -> {
            if (a.web != null) {
                a.web.evaluateJavascript("window.nativeTransport&&window.nativeTransport(" + quoted + ")", null);
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        front = this;

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        web = new WebView(this);
        web.setBackgroundColor(0xFF0A0A12);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return serve(request);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(
                        "(function(){var s=document.createElement('script');"
                                + "s.src='inject-desk.js';s.async=false;"
                                + "document.documentElement.appendChild(s);})();",
                        null);
                replayLibrary();
                if (pending != null) {
                    String cmd = pending;
                    pending = null;
                    deliver(MainActivity.this, cmd);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (chooserCallback != null) chooserCallback.onReceiveValue(null);
                chooserCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILES);
                } catch (Exception e) {
                    chooserCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    protected void onPause() {
        super.onPause();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && !pm.isInteractive() && PlaybackService.playing) {
            PlaybackService.showLock(this);
        }
    }

    @Override
    protected void onDestroy() {
        if (front == this) front = null;
        super.onDestroy();
    }

    private boolean readRequested;

    private File libraryCacheFile() {
        return new File(getFilesDir(), "library-cache.json");
    }

    private void replayLibrary() {
        try {
            File file = libraryCacheFile();
            if (!file.exists() || web == null) return;
            String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            if (raw.isEmpty()) return;
            if (!cacheHasUris(raw)) {
                rescanAll();
                return;
            }
            bindCachedLibrary(raw);
            web.evaluateJavascript("window.onNativeLibrary && window.onNativeLibrary(" + JSONObject.quote(raw) + ")", null);
        } catch (Exception ignored) {}
    }

    private void rememberLibrary(String json) {
        try {
            Files.write(libraryCacheFile().toPath(), json.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private boolean cacheHasUris(String raw) {
        try {
            JSONArray arr = new JSONArray(raw);
            if (arr.length() == 0) return true;
            return arr.getJSONObject(0).has("uri");
        } catch (Exception e) {
            return false;
        }
    }

    private void bindCachedLibrary(String raw) {
        try {
            JSONArray arr = new JSONArray(raw);
            for (int n = 0; n < arr.length(); n++) {
                JSONObject o = arr.getJSONObject(n);
                String uri = o.optString("uri", "");
                if (uri.isEmpty()) continue;
                indexFor(Uri.parse(uri), o.optString("mime", "audio/mpeg"), o.optString("name", "audio"));
            }
        } catch (Exception ignored) {}
    }

    private void askBattery() {
        if (Build.VERSION.SDK_INT < 23) return;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        if (getSharedPreferences("elohim", MODE_PRIVATE).getBoolean("askedBattery", false)) return;
        getSharedPreferences("elohim", MODE_PRIVATE).edit().putBoolean("askedBattery", true).apply();
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private class Bridge {
        @JavascriptInterface
        public void pickFolder() {
            ui.post(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                startActivityForResult(i, REQ_TREE);
            });
        }

        @JavascriptInterface
        public void deleteUri(String index) {
            ui.post(() -> {
                try {
                    int i = Integer.parseInt(index);
                    Uri uri;
                    synchronized (files) { uri = files.get(i); }
                    pendingDeleteUri = uri;
                    attemptDelete(uri);
                } catch (Exception e) {
                    reportDelete(false);
                }
            });
        }

        @JavascriptInterface
        public void playUri(String index, String title, boolean start) {
            ui.post(() -> {
                try {
                    int i = Integer.parseInt(index);
                    Uri uri;
                    synchronized (files) { uri = files.get(i); }
                    PlaybackService.open(MainActivity.this, uri.toString(), title, start);
                    askBattery();
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void playerCmd(String cmd) {
            if (cmd == null) return;
            if (cmd.startsWith("seek:")) {
                try { PlaybackService.seek(MainActivity.this, Long.parseLong(cmd.substring(5))); } catch (Exception ignored) {}
                return;
            }
            if ("play".equals(cmd)) PlaybackService.command(MainActivity.this, PlaybackService.ACTION_PLAY);
            else if ("pause".equals(cmd)) PlaybackService.command(MainActivity.this, PlaybackService.ACTION_PAUSE);
            else if ("toggle".equals(cmd)) PlaybackService.command(MainActivity.this, PlaybackService.ACTION_TOGGLE);
        }

        @JavascriptInterface
        public void setTrack(String title, String artist) {
            PlaybackService.meta(MainActivity.this, title == null ? "" : title, artist == null ? "" : artist);
        }

        @JavascriptInterface
        public void setLockScreen(boolean on) {
            getSharedPreferences("elohim", MODE_PRIVATE).edit().putBoolean("lockScreen", on).apply();
        }

        @JavascriptInterface
        public boolean lockScreenOn() {
            return PlaybackService.lockWanted(MainActivity.this);
        }

        @JavascriptInterface
        public void showLockScreen() {
            ui.post(() -> {
                Intent i = new Intent(MainActivity.this, LockScreenActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            });
        }

        @JavascriptInterface
        public void setPlaying(boolean playing, String title) {
            PlaybackService.state(MainActivity.this, playing, title == null ? "" : title, 0, 0);
        }

        @JavascriptInterface
        public void setPlayback(boolean playing, String title, int positionMs, int durationMs) {
            PlaybackService.state(MainActivity.this, playing, title == null ? "" : title, positionMs, durationMs);
        }

        @JavascriptInterface
        public void setScan(boolean audio, boolean ignored) {
            getSharedPreferences("elohim", MODE_PRIVATE).edit()
                    .putBoolean("scanAudio", audio)
                    .apply();
        }

        @JavascriptInterface
        public String net(String url) {
            if (url == null) return "";
            if (!url.startsWith("https://lrclib.net/")
                    && !url.startsWith("https://itunes.apple.com/")
                    && !url.startsWith("https://en.wikipedia.org/")
                    && !url.startsWith("https://musicbrainz.org/")
                    && !url.startsWith("https://api.lyrics.ovh/")) return "";
            java.net.HttpURLConnection conn = null;
            try {
                conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "Elohim777Player/1.7 (https://github.com/Xplora1t9/fullcrum)");
                conn.setRequestProperty("Accept", "application/json,text/plain,*/*");
                java.io.InputStream in = conn.getInputStream();
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) >= 0 && out.size() < 700000) out.write(buf, 0, n);
                in.close();
                return out.toString("UTF-8");
            } catch (Exception e) {
                return "";
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        @JavascriptInterface
        public void netAsync(final String id, final String url) {
            new Thread(() -> {
                final String body = net(url);
                ui.post(() -> {
                    if (web == null) return;
                    web.evaluateJavascript(
                            "window.__netDone&&window.__netDone(" + JSONObject.quote(id) + "," + JSONObject.quote(body == null ? "" : body) + ")",
                            null);
                });
            }).start();
        }

        @JavascriptInterface
        public void rescan() {
            ui.post(() -> {
                readRequested = true;
                if (!hasMediaPermission()) {
                    askMediaPermission();
                    return;
                }
                rescanAll();
            });
        }

        @JavascriptInterface
        public String audioFormats() {
            return Formats.audioList();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_TREE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri tree = data.getData();
                keepTree(tree);
                if (pendingDeleteUri != null) {
                    Uri kill = pendingDeleteUri;
                    attemptDelete(kill);
                }
                rescanAll();
            } else if (pendingDeleteUri != null) {
                pendingDeleteUri = null;
                deleteAskedWrite = false;
                reportDelete(false);
            }
        } else if (requestCode == REQ_FILES) {
            if (chooserCallback != null) {
                chooserCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
                chooserCallback = null;
            }
        } else if (requestCode == REQ_DELETE) {
            boolean ok = resultCode == RESULT_OK;
            pendingDeleteUri = null;
            reportDelete(ok);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MEDIA && readRequested) {
            readRequested = false;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) rescanAll();
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript(
            "(function(){try{return !!(window.playerBack&&window.playerBack());}catch(e){return false;}})()",
            value -> { if (!"true".equals(value)) moveTaskToBack(true); }
        );
    }

    private void keepTree(Uri tree) {
        try {
            getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception e) {
            try {
                getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
        }
        SharedPreferences p = getSharedPreferences("elohim", MODE_PRIVATE);
        Set<String> trees = new HashSet<>(p.getStringSet("trees", new HashSet<String>()));
        trees.add(tree.toString());
        p.edit().putStringSet("trees", trees).apply();
    }

    private void attemptDelete(Uri uri) {
        if (uri == null) {
            reportDelete(false);
            return;
        }
        if (DocumentsContract.isDocumentUri(this, uri)) {
            try {
                boolean ok = DocumentsContract.deleteDocument(getContentResolver(), uri);
                pendingDeleteUri = null;
                deleteAskedWrite = false;
                reportDelete(ok);
            } catch (SecurityException se) {
                if (deleteAskedWrite) {
                    deleteAskedWrite = false;
                    pendingDeleteUri = null;
                    reportDelete(false);
                } else {
                    deleteAskedWrite = true;
                    askWriteForDelete();
                }
            } catch (Exception e) {
                pendingDeleteUri = null;
                reportDelete(false);
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                PendingIntent pi = MediaStore.createDeleteRequest(
                        getContentResolver(), Collections.singletonList(uri));
                startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                pendingDeleteUri = null;
                reportDelete(false);
            }
            return;
        }
        try {
            int n = getContentResolver().delete(uri, null, null);
            pendingDeleteUri = null;
            reportDelete(n > 0);
        } catch (Exception e) {
            pendingDeleteUri = null;
            reportDelete(false);
        }
    }

    private void askWriteForDelete() {
        if (web != null) {
            web.evaluateJavascript("window.onDeleteNeedsFolder&&window.onDeleteNeedsFolder()", null);
        }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            startActivityForResult(i, REQ_TREE);
        } catch (Exception e) {
            pendingDeleteUri = null;
            reportDelete(false);
        }
    }

    private void reportDelete(boolean ok) {
        ui.post(() -> {
            if (web != null) {
                web.evaluateJavascript("window.onTrackDeleted&&window.onTrackDeleted(" + ok + ")", null);
            }
        });
    }

    private void rescanAll() {
        final SharedPreferences prefs = getSharedPreferences("elohim", MODE_PRIVATE);
        final boolean scanAudio = prefs.getBoolean("scanAudio", false);
        final Set<String> trees = new HashSet<>(prefs.getStringSet("trees", new HashSet<String>()));
        new Thread(() -> {
            JSONArray out = new JSONArray();
            if (hasMediaPermission() && scanAudio) {
                scanStore(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "Library", out);
            }
            for (String s : trees) {
                try {
                    Uri tree = Uri.parse(s);
                    String rootId = DocumentsContract.getTreeDocumentId(tree);
                    String rootName = displayName(DocumentsContract.buildDocumentUriUsingTree(tree, rootId));
                    walk(tree, rootId, rootName == null ? "Music" : rootName, out, 0);
                } catch (Exception ignored) { }
            }
            final String raw = out.toString();
            rememberLibrary(raw);
            final String json = JSONObject.quote(raw);
            ui.post(() -> {
                if (web != null) {
                    web.evaluateJavascript("window.onNativeLibrary && window.onNativeLibrary(" + json + ")", null);
                }
            });
        }).start();
    }

    private void askMediaPermission() {
        if (hasMediaPermission()) return;
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_AUDIO}, REQ_MEDIA);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_MEDIA);
        }
    }

    private boolean hasMediaPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void scanStore(Uri collection, String root, JSONArray out) {
        boolean modern = Build.VERSION.SDK_INT >= 29;
        String[] proj = modern
                ? new String[]{
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.RELATIVE_PATH}
                : new String[]{
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE};
        Cursor c = null;
        try {
            c = getContentResolver().query(collection, proj, null, null, MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
            if (c == null) return;
            int n = 0;
            while (c.moveToNext() && n < SCAN_CAP) {
                long id = c.getLong(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (name == null || !Formats.isAudio(name, mime)) continue;
                String rel = modern ? c.getString(3) : "";
                if (rel == null) rel = "";
                Uri doc = android.content.ContentUris.withAppendedId(collection, id);
                try {
                    JSONObject o = new JSONObject();
                    o.put("path", root + "/" + rel + name);
                    o.put("name", name);
                    o.put("kind", "audio");
                    o.put("uri", doc.toString());
                    o.put("mime", mime == null ? "audio/mpeg" : mime);
                    o.put("i", indexFor(doc, mime, name));
                    out.put(o);
                    n++;
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    private String displayName(Uri doc) {
        Cursor c = null;
        try {
            c = getContentResolver().query(doc, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private void walk(Uri tree, String docId, String path, JSONArray out, int depth) {
        if (depth > 12 || out.length() >= SCAN_CAP) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        Cursor c = null;
        try {
            c = getContentResolver().query(children, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
            }, null, null, null);
            if (c == null) return;
            while (c.moveToNext() && out.length() < SCAN_CAP) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(tree, id, path + "/" + name, out, depth + 1);
                } else if (name != null && Formats.isAudio(name, mime)) {
                    Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    try {
                        JSONObject o = new JSONObject();
                        o.put("path", path + "/" + name);
                        o.put("name", name);
                        o.put("kind", "audio");
                        o.put("uri", doc.toString());
                        o.put("mime", mime == null ? "audio/mpeg" : mime);
                        o.put("i", indexFor(doc, mime, name));
                        out.put(o);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    private int indexFor(Uri doc, String mime, String name) {
        String key = doc.toString();
        synchronized (files) {
            Integer had = indexByDoc.get(key);
            if (had != null) return had;
            int i = files.size();
            files.add(doc);
            mimes.add(mime == null ? "audio/mpeg" : mime);
            indexByDoc.put(key, i);
            return i;
        }
    }

    private WebResourceResponse serve(WebResourceRequest request) {
        Uri uri = request.getUrl();
        if (uri == null || !HOST.equals(uri.getHost())) return null;
        String path = uri.getPath();
        if (path == null) path = "/";
        if (path.startsWith("/saf/")) {
            try {
                int i = Integer.parseInt(path.substring(5));
                Uri doc;
                String mime;
                synchronized (files) {
                    doc = files.get(i);
                    mime = mimes.get(i);
                }
                return stream(doc, mime, request.getRequestHeaders().get("Range"));
            } catch (Exception e) {
                return null;
            }
        }
        if (path.equals("/") || path.isEmpty()) path = "/index.html";
        String asset = "www" + path;
        try {
            InputStream in = getAssets().open(asset);
            String mime = mimeOf(path);
            return new WebResourceResponse(mime, "UTF-8", in);
        } catch (Exception e) {
            return null;
        }
    }

    private WebResourceResponse stream(Uri doc, String mime, String range) throws IOException {
        AssetFileDescriptor afd = getContentResolver().openAssetFileDescriptor(doc, "r");
        if (afd == null) return null;
        long length = afd.getLength();
        FileInputStream fis = new FileInputStream(afd.getFileDescriptor());
        long skip = afd.getStartOffset();
        if (skip > 0) {
            long left = skip;
            while (left > 0) {
                long n = fis.skip(left);
                if (n <= 0) break;
                left -= n;
            }
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept-Ranges", "bytes");
        if (range != null && range.startsWith("bytes=") && length > 0) {
            String spec = range.substring(6);
            long start = 0, end = length - 1;
            int dash = spec.indexOf('-');
            if (dash >= 0) {
                if (dash > 0) start = Long.parseLong(spec.substring(0, dash));
                if (dash < spec.length() - 1) end = Long.parseLong(spec.substring(dash + 1));
            }
            if (end >= length) end = length - 1;
            long total = end - start + 1;
            fis.skip(start);
            headers.put("Content-Range", "bytes " + start + "-" + end + "/" + length);
            headers.put("Content-Length", String.valueOf(total));
            InputStream limited = new FilterInputStream(fis) {
                long left = total;
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    if (left <= 0) return -1;
                    int n = super.read(b, off, (int) Math.min(len, left));
                    if (n > 0) left -= n;
                    return n;
                }
                @Override public int read() throws IOException {
                    if (left <= 0) return -1;
                    int n = super.read();
                    if (n >= 0) left--;
                    return n;
                }
            };
            WebResourceResponse resp = new WebResourceResponse(mime, null, 206, "Partial Content", headers, limited);
            return resp;
        }
        if (length > 0) headers.put("Content-Length", String.valueOf(length));
        return new WebResourceResponse(mime, null, 200, "OK", headers, fis);
    }

    private static String mimeOf(String path) {
        String n = path.toLowerCase(Locale.US);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        if (n.endsWith(".js")) return "application/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }
}

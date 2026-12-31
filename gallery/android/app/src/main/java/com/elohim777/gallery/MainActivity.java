package com.elohim777.gallery;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.net.http.SslError;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private WebView web;
    private final Map<String, Uri> media = new LinkedHashMap<>();
    private int seq = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "GalleryNative");
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (url == null || !"app.local".equals(url.getHost())) return null;
                String path = url.getPath() == null ? "/" : url.getPath();
                try {
                    if (path.equals("/") || path.equals("/index.html")) {
                        return new WebResourceResponse("text/html", "utf-8", getAssets().open("www/index.html"));
                    }
                    if (path.startsWith("/media/")) {
                        String id = Uri.decode(path.substring("/media/".length()));
                        Uri content = media.get(id);
                        if (content == null) return null;
                        if ("1".equals(url.getQueryParameter("thumb"))) return thumb(content);
                        return serveMedia(content, request);
                    }
                    String asset = path.startsWith("/") ? path.substring(1) : path;
                    return new WebResourceResponse(guess(asset), "utf-8", getAssets().open("www/" + asset));
                } catch (Exception e) {
                    return null;
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                if (error != null && error.getUrl() != null && error.getUrl().contains("app.local")) handler.proceed();
                else handler.cancel();
            }
        });
        web.loadUrl("https://app.local/index.html");
        requestAccess();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.galleryBack&&window.galleryBack()", value -> { });
    }

    private void requestAccess() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        android.Manifest.permission.READ_MEDIA_IMAGES,
                        android.Manifest.permission.READ_MEDIA_VIDEO,
                        android.Manifest.permission.ACCESS_MEDIA_LOCATION
                }, 1);
            }
        } else if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        }
    }

    private WebResourceResponse thumb(Uri content) {
        InputStream in = null;
        InputStream in2 = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            in = openStream(content);
            BitmapFactory.decodeStream(in, null, bounds);
            int max = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (max / sample > 480) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = Math.max(1, sample);
            in2 = openStream(content);
            Bitmap bmp = BitmapFactory.decodeStream(in2, null, opts);
            if (bmp == null) {
                try { if (in2 != null) in2.close(); in2 = null; } catch (Exception ignored) {}
                InputStream raw = openStream(content);
                byte[] jpg = embeddedJpeg(raw);
                if (raw != null) raw.close();
                if (jpg != null) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(jpg));
                return null;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 72, bos);
            bmp.recycle();
            return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(bos.toByteArray()));
        } catch (Exception e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { if (in2 != null) in2.close(); } catch (Exception ignored) {}
        }
    }

    private InputStream openStream(Uri content) throws Exception {
        if ("file".equals(content.getScheme())) return new FileInputStream(content.getPath());
        return getContentResolver().openInputStream(content);
    }

    private WebResourceResponse serveMedia(Uri content, WebResourceRequest request) throws Exception {
        if (isRaw(content)) {
            InputStream raw = openStream(content);
            byte[] jpg = embeddedJpeg(raw);
            if (raw != null) raw.close();
            if (jpg != null) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(jpg));
        }
        String mime = getContentResolver().getType(content);
        if (mime == null || mime.isEmpty()) mime = guess(content.toString());
        AssetFileDescriptor afd = null;
        FileInputStream base;
        long length;
        long offset0 = 0;
        if ("file".equals(content.getScheme())) {
            File file = new File(content.getPath());
            length = file.length();
            base = new FileInputStream(file);
        } else {
            afd = getContentResolver().openAssetFileDescriptor(content, "r");
            if (afd == null) return null;
            length = afd.getLength();
            offset0 = afd.getStartOffset();
            base = new FileInputStream(afd.getFileDescriptor());
        }
        String range = null;
        Map<String, String> headersIn = request.getRequestHeaders();
        if (headersIn != null) {
            for (Map.Entry<String, String> entry : headersIn.entrySet()) {
                if ("range".equalsIgnoreCase(entry.getKey())) range = entry.getValue();
            }
        }
        long start = 0;
        long end = length > 0 ? length - 1 : 0;
        boolean partial = false;
        if (range != null && length > 0 && range.startsWith("bytes=")) {
            partial = true;
            String spec = range.substring(6);
            int dash = spec.indexOf('-');
            String left = dash >= 0 ? spec.substring(0, dash) : spec;
            String right = dash >= 0 ? spec.substring(dash + 1) : "";
            if (!left.isEmpty()) start = Long.parseLong(left);
            if (!right.isEmpty()) end = Long.parseLong(right);
            if (start < 0) start = 0;
            if (end >= length) end = length - 1;
        }
        long skip = offset0 + start;
        long skipped = 0;
        while (skipped < skip) {
            long n = base.skip(skip - skipped);
            if (n <= 0) break;
            skipped += n;
        }
        long count = partial ? (end - start + 1) : (length > 0 ? length : Long.MAX_VALUE);
        WebResourceResponse response = new WebResourceResponse(mime, null, new SliceStream(base, afd, count));
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept-Ranges", "bytes");
        if (partial) {
            response.setStatusCodeAndReasonPhrase(206, "Partial Content");
            headers.put("Content-Range", "bytes " + start + "-" + end + "/" + length);
            headers.put("Content-Length", String.valueOf(end - start + 1));
        } else if (length > 0) {
            headers.put("Content-Length", String.valueOf(length));
        }
        response.setResponseHeaders(headers);
        return response;
    }

    private static final class SliceStream extends InputStream {
        private final InputStream in;
        private final AssetFileDescriptor afd;
        private long left;

        SliceStream(InputStream in, AssetFileDescriptor afd, long left) {
            this.in = in;
            this.afd = afd;
            this.left = left;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            int value = in.read();
            if (value >= 0) left--;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (left <= 0) return -1;
            int n = in.read(buffer, offset, (int) Math.min(length, left));
            if (n > 0) left -= n;
            return n;
        }

        @Override
        public void close() throws IOException {
            in.close();
            if (afd != null) afd.close();
        }
    }

    private String guess(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".html")) return "text/html";
        if (lower.endsWith(".js")) return "text/javascript";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".3gp")) return "video/3gpp";
        if (lower.endsWith(".mov")) return "video/quicktime";
        if (lower.endsWith(".nef") || lower.endsWith(".cr2") || lower.endsWith(".arw") || lower.endsWith(".dng")) return "image/x-raw";
        return "application/octet-stream";
    }

    private String kind(String name, String mime, int mediaType) {
        String lower = name == null ? "" : name.toLowerCase(Locale.US);
        if (lower.endsWith(".nef") || lower.endsWith(".cr2") || lower.endsWith(".arw") || lower.endsWith(".dng")
                || lower.endsWith(".orf") || lower.endsWith(".raf") || lower.endsWith(".rw2")) return "raw";
        if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO || (mime != null && mime.startsWith("video"))) return "video";
        if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov")
                || lower.endsWith(".3gp") || lower.endsWith(".avi") || lower.endsWith(".m4v")
                || lower.endsWith(".ts") || lower.endsWith(".m2ts") || lower.endsWith(".mts")
                || lower.endsWith(".flv") || lower.endsWith(".wmv") || lower.endsWith(".mpeg")
                || lower.endsWith(".mpg") || lower.endsWith(".vob") || lower.endsWith(".f4v")) return "video";
        return "image";
    }

    private String put(Uri uri) {
        String id = "m" + (seq++);
        media.put(id, uri);
        return id;
    }

    private JSONObject item(String id, String name, String kind, String mime, String folder, long date, long size) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name == null ? "media" : name);
        o.put("kind", kind);
        o.put("mime", mime == null ? "" : mime);
        o.put("folder", folder == null || folder.isEmpty() ? "Library" : folder);
        o.put("date", date);
        o.put("size", size);
        return o;
    }

    private boolean isRaw(Uri content) {
        String name = "";
        try (android.database.Cursor c = getContentResolver().query(
                content,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        } catch (Exception ignored) {
        }
        if (name.isEmpty() && content != null && content.getLastPathSegment() != null) {
            name = content.getLastPathSegment();
        }
        String s = (name + (content == null ? "" : content.toString())).toLowerCase(Locale.US);
        return s.endsWith(".nef") || s.endsWith(".cr2") || s.endsWith(".arw") || s.endsWith(".dng")
                || s.endsWith(".orf") || s.endsWith(".raf") || s.endsWith(".rw2") || s.endsWith(".nrw")
                || s.contains(".nef") || s.contains(".dng") || s.contains(".cr2") || s.contains(".arw");
    }

    private byte[] embeddedJpeg(InputStream in) throws IOException {
        if (in == null) return null;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = in.read(buf)) >= 0 && total < 12000000) {
            all.write(buf, 0, n);
            total += n;
        }
        byte[] data = all.toByteArray();
        int start = -1;
        for (int i = 0; i < data.length - 3; i++) {
            if ((data[i] & 0xff) == 0xff && (data[i + 1] & 0xff) == 0xd8 && (data[i + 2] & 0xff) == 0xff) {
                start = i;
                break;
            }
        }
        if (start < 0) return null;
        int end = -1;
        for (int i = data.length - 2; i > start; i--) {
            if ((data[i] & 0xff) == 0xff && (data[i + 1] & 0xff) == 0xd9) {
                end = i + 2;
                break;
            }
        }
        if (end < 0) return null;
        byte[] jpg = new byte[end - start];
        System.arraycopy(data, start, jpg, 0, jpg.length);
        return jpg;
    }

    private void readExif(InputStream in, JSONObject o) {
        if (in == null) return;
        try {
            ExifInterface exif = new ExifInterface(in);
            putTag(o, "Camera", exif.getAttribute(ExifInterface.TAG_MAKE));
            putTag(o, "Model", exif.getAttribute(ExifInterface.TAG_MODEL));
            putTag(o, "Lens", exif.getAttribute("LensModel"));
            putTag(o, "Taken", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL));
            putTag(o, "Width", exif.getAttribute(ExifInterface.TAG_IMAGE_WIDTH));
            if (!o.has("Width")) putTag(o, "Width", exif.getAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION));
            putTag(o, "Height", exif.getAttribute(ExifInterface.TAG_IMAGE_LENGTH));
            if (!o.has("Height")) putTag(o, "Height", exif.getAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION));
            putTag(o, "Orientation", exif.getAttribute(ExifInterface.TAG_ORIENTATION));
            putTag(o, "F number", exif.getAttribute(ExifInterface.TAG_F_NUMBER));
            putTag(o, "Exposure", exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME));
            putTag(o, "ISO", exif.getAttribute("PhotographicSensitivity"));
            if (!o.has("ISO")) putTag(o, "ISO", exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS));
            putTag(o, "Focal length", exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH));
            putTag(o, "White balance", exif.getAttribute(ExifInterface.TAG_WHITE_BALANCE));
            putTag(o, "Flash", exif.getAttribute(ExifInterface.TAG_FLASH));
            putTag(o, "Software", exif.getAttribute(ExifInterface.TAG_SOFTWARE));
            putTag(o, "Artist", exif.getAttribute(ExifInterface.TAG_ARTIST));
            putTag(o, "Copyright", exif.getAttribute(ExifInterface.TAG_COPYRIGHT));
            float[] lat = new float[2];
            if (exif.getLatLong(lat)) {
                o.put("Latitude", String.valueOf(lat[0]));
                o.put("Longitude", String.valueOf(lat[1]));
            }
        } catch (Exception ignored) {
        }
    }

    private void readVideo(Uri uri, JSONObject o) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(this, uri);
            putTag(o, "Duration ms", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            putTag(o, "Width", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            putTag(o, "Height", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            putTag(o, "Rotation", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            putTag(o, "Bitrate", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE));
            putTag(o, "Frame rate", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE));
            putTag(o, "Codec", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE));
            putTag(o, "Title", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
            putTag(o, "Artist", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
            putTag(o, "Album", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
            putTag(o, "Date", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE));
            putTag(o, "Location", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION));
        } catch (Exception ignored) {
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    private void putTag(JSONObject o, String key, String value) throws Exception {
        if (value != null && !value.isEmpty() && !"null".equals(value)) o.put(key, value);
    }

    private String scanLibrary() {
        JSONArray out = new JSONArray();
        String[] proj = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME,
                MediaStore.Files.FileColumns.MEDIA_TYPE
        };
        String sel = MediaStore.Files.FileColumns.MEDIA_TYPE + "=? OR "
                + MediaStore.Files.FileColumns.MEDIA_TYPE + "=? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ? OR "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ?";
        String[] args = {
                String.valueOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE),
                String.valueOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO),
                "%.nef", "%.NEF", "%.dng", "%.cr2", "%.arw", "%.orf", "%.raf", "%.rw2"
        };
        try (android.database.Cursor c = getContentResolver().query(
                MediaStore.Files.getContentUri("external"),
                proj, sel, args,
                MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC")) {
            if (c != null) {
                int n = 0;
                while (c.moveToNext() && n < 8000) {
                    long row = c.getLong(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    long size = c.getLong(3);
                    long date = c.getLong(4) * 1000L;
                    String folder = c.getString(5);
                    int type = c.getInt(6);
                    Uri uri = android.content.ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), row);
                    String id = put(uri);
                    out.put(item(id, name, kind(name, mime, type), mime, folder, date, size));
                    n++;
                }
            }
        } catch (Exception ignored) {
        }
        return out.toString();
    }

    private File[] statusDirs() {
        return new File[]{
                new File("/storage/emulated/0/WhatsApp/Media/.Statuses"),
                new File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/.Statuses"),
                new File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"),
                new File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video"),
                new File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Animated Gifs"),
                new File("/storage/emulated/0/WhatsApp Business/Media/.Statuses"),
                new File("/storage/emulated/0/Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses")
        };
    }

    private String scanStatuses() {
        JSONArray out = new JSONArray();
        try {
            for (File dir : statusDirs()) {
                File[] files = dir.listFiles();
                if (files == null) continue;
                for (File file : files) {
                    if (!file.isFile()) continue;
                    String name = file.getName();
                    if (name.startsWith(".") || name.endsWith(".nomedia")) continue;
                    String id = put(Uri.fromFile(file));
                    String folder = dir.getAbsolutePath().contains("w4b") ? "WhatsApp Business" : "WhatsApp";
                    out.put(item(id, name, kind(name, guess(name), 0), guess(name), folder, file.lastModified(), file.length()));
                }
            }
        } catch (Exception ignored) {
        }
        return out.toString();
    }

    private String scanSaved() {
        JSONArray out = new JSONArray();
        String sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
        String[] args = {"%Elohim777%"};
        String[] proj = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MEDIA_TYPE
        };
        try (android.database.Cursor c = getContentResolver().query(
                MediaStore.Files.getContentUri("external"),
                proj, sel, args, MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    long row = c.getLong(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    long size = c.getLong(3);
                    long date = c.getLong(4) * 1000L;
                    int type = c.getInt(5);
                    Uri uri = android.content.ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), row);
                    out.put(item(put(uri), name, kind(name, mime, type), mime, "Saved status", date, size));
                }
            }
        } catch (Exception ignored) {
        }
        return out.toString();
    }

    private void copyToGallery(Uri source, String name, boolean video) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        String mime = video ? "video/mp4" : "image/jpeg";
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".png")) mime = "image/png";
        if (lower.endsWith(".webp")) mime = "image/webp";
        if (lower.endsWith(".mp4")) mime = "video/mp4";
        if (lower.endsWith(".3gp")) mime = "video/3gpp";
        if (lower.endsWith(".mkv")) mime = "video/x-matroska";
        if (lower.endsWith(".webm")) mime = "video/webm";
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, video ? "Movies/Elohim777" : "Pictures/Elohim777");
        }
        Uri collection = video
                ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Uri dest = getContentResolver().insert(collection, values);
        if (dest == null) return;
        InputStream in = "file".equals(source.getScheme())
                ? new FileInputStream(source.getPath())
                : getContentResolver().openInputStream(source);
        OutputStream out = getContentResolver().openOutputStream(dest);
        byte[] buf = new byte[8192];
        int n;
        while (in != null && out != null && (n = in.read(buf)) >= 0) out.write(buf, 0, n);
        if (in != null) in.close();
        if (out != null) out.close();
    }

    public class Bridge {
        @JavascriptInterface
        public void requestAccess() {
            runOnUiThread(MainActivity.this::requestAccess);
        }

        @JavascriptInterface
        public String scan() {
            return scanLibrary();
        }

        @JavascriptInterface
        public String statuses() {
            return scanStatuses();
        }

        @JavascriptInterface
        public String savedStatuses() {
            return scanSaved();
        }

        @JavascriptInterface
        public void play(String id) {
            playWith(id, false, 0);
        }

        @JavascriptInterface
        public void playVideo(String id, boolean loop, int posMs) {
            playWith(id, loop, posMs);
        }

        private void playWith(String id, boolean loop, int posMs) {
            Uri uri = media.get(id);
            if (uri == null) return;
            runOnUiThread(() -> {
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.setData(uri);
                intent.putExtra("loop", loop);
                intent.putExtra("pos", (long) Math.max(0, posMs));
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public String info(String id) {
            Uri uri = media.get(id);
            JSONObject o = new JSONObject();
            if (uri == null) return o.toString();
            try {
                o.put("Location", uri.toString());
                if (isRaw(uri)) {
                    InputStream raw = openStream(uri);
                    byte[] jpg = embeddedJpeg(raw);
                    if (raw != null) raw.close();
                    if (jpg != null) readExif(new ByteArrayInputStream(jpg), o);
                } else {
                    String mime = getContentResolver().getType(uri);
                    if (mime != null && mime.startsWith("video")) readVideo(uri, o);
                    else {
                        InputStream in = openStream(uri);
                        readExif(in, o);
                        if (in != null) in.close();
                    }
                }
            } catch (Exception ignored) {
            }
            return o.toString();
        }

        @JavascriptInterface
        public boolean remove(String id) {
            Uri uri = media.get(id);
            if (uri == null) return false;
            try {
                if (Build.VERSION.SDK_INT >= 30 && !"file".equals(uri.getScheme())) {
                    android.app.PendingIntent pi = MediaStore.createDeleteRequest(
                            getContentResolver(), java.util.Collections.singletonList(uri));
                    runOnUiThread(() -> {
                        try {
                            startIntentSenderForResult(pi.getIntentSender(), 91, null, 0, 0, 0);
                        } catch (Exception ignored) {}
                    });
                    media.remove(id);
                    return true;
                }
                int n = getContentResolver().delete(uri, null, null);
                if (n > 0) media.remove(id);
                return n > 0;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void saveStatus(String id) {
            Uri uri = media.get(id);
            if (uri == null) return;
            String name = uri.getLastPathSegment();
            if (name == null) name = "status";
            boolean video = kind(name, "", 0).equals("video");
            try {
                copyToGallery(uri, name, video);
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public void share(String id, String target) {
            Uri uri = media.get(id);
            if (uri == null) return;
            runOnUiThread(() -> {
                Intent send = new Intent(Intent.ACTION_SEND);
                String mime = getContentResolver().getType(uri);
                send.setType(mime == null ? "*/*" : mime);
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if ("lightroom".equals(target)) send.setPackage("com.adobe.lrmobile");
                else if ("picsart".equals(target)) send.setPackage("com.picsart.studio");
                try {
                    startActivity(Intent.createChooser(send, "Send photo"));
                } catch (Exception e) {
                    send.setPackage(null);
                    startActivity(Intent.createChooser(send, "Send photo"));
                }
            });
        }

        @JavascriptInterface
        public void saveImage(String dataUrl, String name) {
            try {
                int comma = dataUrl.indexOf(',');
                byte[] bytes = Base64.decode(comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl, Base64.DEFAULT);
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, name == null ? "elohim777-edit.jpg" : name);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                if (Build.VERSION.SDK_INT >= 29) {
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Elohim777");
                }
                Uri dest = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (dest == null) return;
                OutputStream out = getContentResolver().openOutputStream(dest);
                if (out != null) {
                    out.write(bytes);
                    out.close();
                }
            } catch (Exception ignored) {
            }
        }
    }
}

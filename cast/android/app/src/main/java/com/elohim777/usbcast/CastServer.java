package com.elohim777.usbcast;

import android.content.res.AssetManager;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny HTTP server. Only answers connections that arrive over loopback (adb forward)
 * or a USB network interface (USB tethering). Everything else is dropped.
 */
final class CastServer {
    static final int PORT = 8777;
    private static final String BOUNDARY = "usbcastframe";

    static final class Frames {
        private byte[] jpeg;
        private long seq;
        private int w, h;

        synchronized void put(byte[] data, int width, int height) {
            jpeg = data;
            w = width;
            h = height;
            seq++;
            notifyAll();
        }

        synchronized long seq() { return seq; }
        synchronized byte[] jpeg() { return jpeg; }
        synchronized int width() { return w; }
        synchronized int height() { return h; }

        synchronized long await(long last, long timeoutMs) throws InterruptedException {
            if (seq == last) wait(timeoutMs);
            return seq;
        }
    }

    private final AssetManager assets;
    private final Frames frames;
    private final String pin;
    private final String deviceName;
    private volatile boolean running;
    private ServerSocket server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, int[]> fails = new HashMap<>();

    CastServer(AssetManager assets, Frames frames, String pin, String deviceName) {
        this.assets = assets;
        this.frames = frames;
        this.pin = pin;
        this.deviceName = deviceName;
    }

    void start() throws IOException {
        server = new ServerSocket(PORT, 8, null);
        server.setReuseAddress(true);
        running = true;
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    final Socket s = server.accept();
                    pool.execute(() -> handle(s));
                } catch (IOException e) {
                    if (!running) break;
                }
            }
        }, "usbcast-accept");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    private void handle(Socket s) {
        try {
            InetAddress local = s.getLocalAddress();
            InetAddress remote = s.getInetAddress();
            if (!NetUtil.isAllowedLocal(local) || !NetUtil.isAllowedRemote(remote)) {
                s.close();
                return;
            }
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String line = readLine(in);
            if (line == null) { s.close(); return; }
            String[] parts = line.split(" ");
            if (parts.length < 2) { s.close(); return; }
            String method = parts[0];
            String target = parts[1];
            while (true) {
                String h = readLine(in);
                if (h == null || h.isEmpty()) break;
            }

            String path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            Map<String, String> params = parseQuery(query);

            if ("OPTIONS".equals(method)) {
                respond(out, 204, "text/plain", new byte[0]);
            } else if (!"GET".equals(method)) {
                respond(out, 405, "text/plain", "Method not allowed".getBytes(StandardCharsets.UTF_8));
            } else if (path.equals("/") || path.equals("/index.html") || path.equals("/viewer.html")) {
                respond(out, 200, "text/html; charset=utf-8", readAsset("www/viewer.html"));
            } else if (path.equals("/api/info")) {
                String json = "{\"app\":\"ELOHIM777-USBCast\",\"name\":" + jsonStr(deviceName)
                        + ",\"width\":" + frames.width() + ",\"height\":" + frames.height()
                        + ",\"pin\":true,\"live\":" + (frames.jpeg() != null) + "}";
                respond(out, 200, "application/json", json.getBytes(StandardCharsets.UTF_8));
            } else if (path.equals("/frame") || path.equals("/stream")) {
                int auth = checkPin(remote.getHostAddress(), params.get("pin"));
                if (auth == 429) {
                    respond(out, 429, "text/plain", "Too many wrong PINs. Wait a minute.".getBytes(StandardCharsets.UTF_8));
                } else if (auth != 200) {
                    respond(out, 401, "text/plain", "Wrong PIN".getBytes(StandardCharsets.UTF_8));
                } else if (path.equals("/frame")) {
                    byte[] j = frames.jpeg();
                    if (j == null) respond(out, 503, "text/plain", "No frame yet".getBytes(StandardCharsets.UTF_8));
                    else respond(out, 200, "image/jpeg", j);
                } else {
                    stream(s, out);
                }
            } else {
                respond(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
            }
            out.flush();
        } catch (IOException ignored) {
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    private void stream(Socket s, OutputStream out) throws IOException {
        s.setSoTimeout(0);
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: multipart/x-mixed-replace; boundary=" + BOUNDARY + "\r\n"
                + "Cache-Control: no-store\r\nPragma: no-cache\r\nConnection: close\r\n"
                + "Access-Control-Allow-Origin: *\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        long last = -1;
        try {
            while (running && !s.isClosed()) {
                long now = frames.await(last, 1000);
                byte[] j = frames.jpeg();
                if (j == null) continue;
                last = now;
                out.write(("--" + BOUNDARY + "\r\nContent-Type: image/jpeg\r\nContent-Length: " + j.length + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                out.write(j);
                out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
            }
        } catch (InterruptedException | SocketException ignored) {
        }
    }

    private synchronized int checkPin(String ip, String given) {
        long nowS = System.currentTimeMillis() / 1000;
        int[] f = fails.get(ip);
        if (f == null) { f = new int[]{0, 0}; fails.put(ip, f); }
        if (f[1] > nowS) return 429;
        boolean ok = given != null && MessageDigest.isEqual(
                given.getBytes(StandardCharsets.UTF_8), pin.getBytes(StandardCharsets.UTF_8));
        if (ok) { f[0] = 0; return 200; }
        if (++f[0] >= 5) { f[0] = 0; f[1] = (int) (nowS + 60); return 429; }
        return 401;
    }

    private static void respond(OutputStream out, int code, String type, byte[] body) throws IOException {
        String reason = code == 200 ? "OK" : code == 204 ? "No Content" : code == 401 ? "Unauthorized"
                : code == 404 ? "Not Found" : code == 405 ? "Method Not Allowed" : code == 429 ? "Too Many Requests"
                : code == 503 ? "Service Unavailable" : "Error";
        String head = "HTTP/1.1 " + code + " " + reason + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Private-Network: true\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
    }

    private byte[] readAsset(String name) throws IOException {
        try (InputStream is = assets.open(name)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("line too long");
        }
        if (c == -1 && sb.length() == 0) return null;
        return sb.toString();
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        for (String kv : q.split("&")) {
            if (kv.isEmpty()) continue;
            int i = kv.indexOf('=');
            try {
                String k = java.net.URLDecoder.decode(i < 0 ? kv : kv.substring(0, i), "UTF-8");
                String v = i < 0 ? "" : java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8");
                m.put(k, v);
            } catch (Exception ignored) { }
        }
        return m;
    }

    private static String jsonStr(String s) {
        if (s == null) s = "";
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.append('"').toString();
    }
}

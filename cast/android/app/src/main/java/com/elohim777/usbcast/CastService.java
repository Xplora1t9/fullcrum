package com.elohim777.usbcast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

public class CastService extends Service {
    static final String ACTION_STOP = "com.elohim777.usbcast.STOP";
    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    static final String EXTRA_PIN = "pin";
    static final String EXTRA_LONG = "longSide";
    static final String EXTRA_FPS = "fps";

    private static volatile boolean running;
    private static volatile String pinShown = "";

    static boolean isRunning() { return running; }
    static String pin() { return pinShown; }

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private CastServer server;
    private HandlerThread thread;
    private CastServer.Frames frames;
    private int width;
    private int height;
    private long frameGap = 100;
    private long lastFrame;
    private volatile boolean busy;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        promote();
        if (running) return START_NOT_STICKY;
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        int code = intent.getIntExtra(EXTRA_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        String pin = intent.getStringExtra(EXTRA_PIN);
        int longSide = intent.getIntExtra(EXTRA_LONG, 720);
        int fps = intent.getIntExtra(EXTRA_FPS, 10);
        if (code == 0 || data == null || pin == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        frameGap = Math.max(50, 1000 / Math.max(1, fps));
        pinShown = pin;
        try {
            startCapture(code, data, pin, longSide);
        } catch (Exception e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void promote() {
        Notification note = buildNote();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, note);
        }
    }

    private void startCapture(int code, Intent data, String pin, int longSide) throws Exception {
        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = manager.getMediaProjection(code, data);
        if (projection == null) throw new IllegalStateException("no projection");

        thread = new HandlerThread("usbcast-capture");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() { stopSelf(); }
        }, handler);

        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        wm.getDefaultDisplay().getRealMetrics(metrics);
        int[] size = fit(metrics.widthPixels, metrics.heightPixels, longSide);
        width = size[0];
        height = size[1];
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(this::onImage, handler);
        display = projection.createVirtualDisplay(
                "Elohim777Cast",
                width,
                height,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(),
                null,
                handler);

        frames = new CastServer.Frames();
        String name = android.os.Build.MODEL == null ? "Phone" : android.os.Build.MODEL;
        server = new CastServer(getAssets(), frames, pin, name);
        server.start();
        running = true;
    }

    private void onImage(ImageReader imageReader) {
        Image image = null;
        try {
            image = imageReader.acquireLatestImage();
        } catch (Exception ignored) { }
        if (image == null) return;
        long now = System.currentTimeMillis();
        if (busy || now - lastFrame < frameGap) {
            image.close();
            return;
        }
        busy = true;
        lastFrame = now;
        try {
            byte[] jpeg = encode(image);
            if (jpeg != null && frames != null) frames.put(jpeg, width, height);
        } catch (Exception ignored) {
        } finally {
            image.close();
            busy = false;
        }
    }

    private byte[] encode(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        int rowWidth = rowStride / pixelStride;
        Bitmap full = Bitmap.createBitmap(rowWidth, height, Bitmap.Config.ARGB_8888);
        buffer.rewind();
        full.copyPixelsFromBuffer(buffer);
        Bitmap cropped = full;
        if (rowWidth != width) cropped = Bitmap.createBitmap(full, 0, 0, width, height);
        ByteArrayOutputStream bos = new ByteArrayOutputStream(width * height / 6);
        cropped.compress(Bitmap.CompressFormat.JPEG, 60, bos);
        if (cropped != full) cropped.recycle();
        full.recycle();
        return bos.toByteArray();
    }

    private Notification buildNote() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel("cast", "Screen cast", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
        }
        Intent stop = new Intent(this, CastService.class).setAction(ACTION_STOP);
        PendingIntent pending = PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_IMMUTABLE);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "cast")
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("ELOHIM 777 CAST")
                .setContentText("The phone screen is going to the computer")
                .setContentIntent(content)
                .setOngoing(true)
                .addAction(0, "Stop", pending)
                .build();
    }

    @Override
    public void onDestroy() {
        running = false;
        if (server != null) server.stop();
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        if (thread != null) thread.quitSafely();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        super.onDestroy();
    }

    static int[] fit(int sw, int sh, int longSide) {
        if (sw < 2) sw = 2;
        if (sh < 2) sh = 2;
        int w;
        int h;
        if (sw >= sh) {
            w = longSide;
            h = Math.max(2, sh * longSide / sw);
        } else {
            h = longSide;
            w = Math.max(2, sw * longSide / sh);
        }
        if ((w & 1) == 1) w--;
        if ((h & 1) == 1) h--;
        return new int[]{Math.max(2, w), Math.max(2, h)};
    }
}

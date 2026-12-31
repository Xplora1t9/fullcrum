package com.elohim777.gallery;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;

/** Small video window that stays above other apps until it is closed. */
public class FloatService extends Service {
    private WindowManager windows;
    private View panel;
    private WindowManager.LayoutParams params;
    private ExoPlayer player;
    private int width;
    private int height;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopMe();
            return START_NOT_STICKY;
        }
        if (intent != null && "toggle".equals(intent.getAction()) && player != null) {
            if (player.isPlaying()) player.pause();
            else player.play();
            return START_NOT_STICKY;
        }
        ArrayList<String> uris = intent == null ? null : intent.getStringArrayListExtra("uris");
        ArrayList<String> names = intent == null ? null : intent.getStringArrayListExtra("names");
        int index = intent == null ? 0 : intent.getIntExtra("index", 0);
        long pos = intent == null ? 0 : intent.getLongExtra("pos", 0);
        note();
        if (uris == null || uris.isEmpty()) {
            stopMe();
            return START_NOT_STICKY;
        }
        show(uris, names, index, pos);
        return START_NOT_STICKY;
    }

    private void note() {
        String channel = "gallery-float";
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(channel) == null) {
            manager.createNotificationChannel(new NotificationChannel(channel, "Gallery video", NotificationManager.IMPORTANCE_LOW));
        }
        Intent pause = new Intent(this, FloatService.class).setAction("toggle");
        PendingIntent action = PendingIntent.getService(this, 2, pause, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channel)
                : new Notification.Builder(this);
        Notification notification = builder
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Elohim 777 Gallery")
                .setContentText("Video is playing over other apps")
                .setContentIntent(content)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Pause / Play", action).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(41, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(41, notification);
    }

    private void show(ArrayList<String> uris, ArrayList<String> names, int index, long pos) {
        hide();
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        width = dp(280);
        height = dp(188);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xF0101014);
        PlayerView screen = new PlayerView(this);
        screen.setUseController(false);
        screen.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        root.addView(screen, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button play = small("Play");
        Button close = small("Close");
        Button size = small("Size");
        bar.addView(play);
        bar.addView(size);
        bar.addView(close);
        root.addView(bar);
        player = new ExoPlayer.Builder(this).build();
        ArrayList<MediaItem> items = new ArrayList<>();
        for (int i = 0; i < uris.size(); i++) {
            String name = names != null && i < names.size() ? names.get(i) : "Video";
            items.add(new MediaItem.Builder()
                    .setUri(Uri.parse(uris.get(i)))
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(name).build())
                    .build());
        }
        if (index < 0 || index >= items.size()) index = 0;
        player.setMediaItems(items, index, Math.max(0, pos));
        player.prepare();
        player.play();
        screen.setPlayer(player);
        play.setOnClickListener(v -> {
            if (player.isPlaying()) {
                player.pause();
                play.setText("Play");
            } else {
                player.play();
                play.setText("Pause");
            }
        });
        play.setText("Pause");
        close.setOnClickListener(v -> stopMe());
        size.setOnClickListener(v -> {
            width = width < dp(340) ? dp(360) : dp(220);
            height = width < dp(340) ? dp(240) : dp(150);
            params.width = width;
            params.height = height;
            windows.updateViewLayout(panel, params);
        });
        bar.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            int startX;
            int startY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = params.x;
                    startY = params.y;
                    return true;
                }
                if (event.getAction() == MotionEvent.ACTION_MOVE) {
                    params.x = startX + (int) (event.getRawX() - downX);
                    params.y = startY + (int) (event.getRawY() - downY);
                    windows.updateViewLayout(panel, params);
                    return true;
                }
                return false;
            }
        });
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params = new WindowManager.LayoutParams(
                width,
                height,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = dp(16);
        params.y = dp(80);
        panel = root;
        windows.addView(panel, params);
    }

    private Button small(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(0xFFF6E7DB);
        b.setBackgroundColor(0x00000000);
        b.setPadding(8, 0, 8, 0);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void hide() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (windows != null && panel != null) {
            try { windows.removeView(panel); } catch (Exception ignored) {}
            panel = null;
        }
    }

    private void stopMe() {
        hide();
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        hide();
        super.onDestroy();
    }
}

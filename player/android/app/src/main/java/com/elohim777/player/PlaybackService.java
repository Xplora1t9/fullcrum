package com.elohim777.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Foreground media session. The notification shade and the lock screen both
 * read this session, and the home-screen widget sends the same actions.
 */
public class PlaybackService extends Service {

    public static final String ACTION_PLAY = "com.elohim777.player.PLAY";
    public static final String ACTION_PAUSE = "com.elohim777.player.PAUSE";
    public static final String ACTION_TOGGLE = "com.elohim777.player.TOGGLE";
    public static final String ACTION_NEXT = "com.elohim777.player.NEXT";
    public static final String ACTION_PREV = "com.elohim777.player.PREV";
    public static final String ACTION_SEEK = "com.elohim777.player.SEEK";
    public static final String ACTION_OPEN = "com.elohim777.player.OPEN";
    public static final String ACTION_STATE = "com.elohim777.player.STATE";

    private static final String CHANNEL = "playback";
    private static final int NOTIF_ID = 777;

    static volatile boolean running = false;
    static volatile boolean playing = false;
    static volatile String title = "Elohim 777";
    static volatile long position;
    static volatile long duration;

    private MediaSession session;
    private MediaPlayer player;
    private final Handler tick = new Handler(Looper.getMainLooper());
    private boolean foregrounded;
    private AudioFocusRequest focusRequest;
    private boolean noisyRegistered;

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pauseForRoute();
        }
    };

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pauseForRoute();
            }
        }
    };

    private void pauseForRoute() {
        if (player != null) {
            try { if (player.isPlaying()) player.pause(); } catch (Exception ignored) {}
        }
        playing = false;
        publish();
        dispatch("pause");
    }

    private void requestFocus() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        if (focusRequest == null) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setOnAudioFocusChangeListener(focusListener)
                    .build();
        }
        am.requestAudioFocus(focusRequest);
    }

    private void abandonFocus() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null || focusRequest == null) return;
        am.abandonAudioFocusRequest(focusRequest);
    }

    static void open(Context c, String uri, String title, boolean start) {
        Intent i = new Intent(c, PlaybackService.class).setAction(ACTION_OPEN);
        i.putExtra("uri", uri);
        i.putExtra("title", title == null ? "" : title);
        i.putExtra("start", start);
        launch(c, i);
    }

    static void command(Context c, String action) {
        launch(c, new Intent(c, PlaybackService.class).setAction(action));
    }

    static void seek(Context c, long pos) {
        Intent i = new Intent(c, PlaybackService.class).setAction(ACTION_SEEK);
        i.putExtra("pos", pos);
        launch(c, i);
    }

    static void state(Context c, boolean isPlaying, String track, long pos, long dur) {
        Intent i = new Intent(c, PlaybackService.class).setAction(ACTION_STATE);
        i.putExtra("playing", isPlaying);
        i.putExtra("title", track);
        i.putExtra("pos", pos);
        i.putExtra("dur", dur);
        launch(c, i);
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, PlaybackService.class));
    }

    private static void launch(Context c, Intent i) {
        try {
            if (running) c.startService(i);
            else c.startForegroundService(i);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "Elohim777");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                requestFocus();
                try {
                    if (player != null && !player.isPlaying()) player.start();
                    playing = player != null && player.isPlaying();
                } catch (Exception ignored) {
                    playing = false;
                }
                publish();
                if (playing) dispatch("play");
            }

            @Override
            public void onPause() {
                if (player != null && player.isPlaying()) player.pause();
                playing = false;
                publish();
                dispatch("pause");
            }

            @Override
            public void onSkipToNext() {
                dispatch("next");
            }

            @Override
            public void onSkipToPrevious() {
                dispatch("prev");
            }

            @Override
            public void onSeekTo(long pos) {
                position = pos;
                if (player != null) {
                    try { player.seekTo((int) pos); } catch (Exception ignored) {}
                }
                publish();
                dispatch("seek:" + pos);
            }
        });
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setPlaybackToLocal(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        session.setActive(true);
        if (!noisyRegistered) {
            IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(noisy, filter);
            }
            noisyRegistered = true;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_OPEN.equals(action) && intent != null) {
            String uri = intent.getStringExtra("uri");
            String t = intent.getStringExtra("title");
            if (t != null && !t.isEmpty()) title = t;
            boolean start = intent.getBooleanExtra("start", true);
            if (uri != null) openUri(uri, start);
        } else if (ACTION_SEEK.equals(action) && intent != null) {
            long pos = intent.getLongExtra("pos", 0);
            position = pos;
            if (player != null) {
                try { player.seekTo((int) pos); } catch (Exception ignored) {}
            }
            publish();
        } else if (ACTION_STATE.equals(action) && intent != null) {
            playing = intent.getBooleanExtra("playing", false);
            String t = intent.getStringExtra("title");
            if (t != null && !t.isEmpty()) title = t;
            position = intent.getLongExtra("pos", position);
            duration = intent.getLongExtra("dur", duration);
            publish();
        } else if (ACTION_PLAY.equals(action)) {
            session.getController().getTransportControls().play();
        } else if (ACTION_PAUSE.equals(action)) {
            session.getController().getTransportControls().pause();
        } else if (ACTION_TOGGLE.equals(action)) {
            if (playing) session.getController().getTransportControls().pause();
            else session.getController().getTransportControls().play();
        } else if (ACTION_NEXT.equals(action)) {
            session.getController().getTransportControls().skipToNext();
        } else if (ACTION_PREV.equals(action)) {
            session.getController().getTransportControls().skipToPrevious();
        } else {
            if (intent != null) {
                String t = intent.getStringExtra("title");
                if (t != null && !t.isEmpty()) title = t;
            }
            publish();
        }
        return START_STICKY;
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (player != null) {
                try {
                    position = player.getCurrentPosition();
                    duration = Math.max(duration, player.getDuration());
                    playing = player.isPlaying();
                } catch (Exception ignored) {}
                MainActivity.clock(position, duration, playing);
            }
            tick.postDelayed(this, 500);
        }
    };

    private void openUri(String uri, boolean start) {
        publish();
        if (player != null) {
            try { player.reset(); } catch (Exception ignored) { player = null; }
        }
        if (player == null) player = new MediaPlayer();
        try {
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            player.setDataSource(this, Uri.parse(uri));
            player.setOnPreparedListener(mp -> {
                duration = mp.getDuration();
                if (start) {
                    requestFocus();
                    mp.start();
                    playing = true;
                }
                publish();
                tick.removeCallbacks(ticker);
                tick.post(ticker);
            });
            player.setOnCompletionListener(mp -> {
                playing = false;
                publish();
                dispatch("ended");
            });
            player.setOnErrorListener((mp, what, extra) -> {
                dispatch("native-error");
                return true;
            });
            player.prepareAsync();
        } catch (Exception e) {
            dispatch("native-error");
        }
    }

    private void publish() {
        Notification n = buildNotification();
        if (!foregrounded) {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
            foregrounded = true;
            running = true;
        } else {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.notify(NOTIF_ID, n);
            running = true;
        }
        if (session != null) {
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Elohim 777")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(0, duration))
                    .build());
            int state = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                    .setState(state, Math.max(0, position), playing ? 1f : 0f)
                    .build());
        }
        MiniPlayerWidget.push(this);
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            ch.setDescription("Lock screen and notification music controls");
            nm.createNotificationChannel(ch);
        }

        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        int playIcon = playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        String playLabel = playing ? "Pause" : "Play";
        String playAction = playing ? ACTION_PAUSE : ACTION_PLAY;

        return new Notification.Builder(this, CHANNEL)
                .setContentTitle(title)
                .setContentText(playing ? "Playing" : "Paused")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(openPi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(playing)
                .addAction(new Notification.Action(android.R.drawable.ic_media_previous, "Previous", pi(ACTION_PREV, 10)))
                .addAction(new Notification.Action(playIcon, playLabel, pi(playAction, 11)))
                .addAction(new Notification.Action(android.R.drawable.ic_media_next, "Next", pi(ACTION_NEXT, 12)))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private PendingIntent pi(String action, int code) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void dispatch(String cmd) {
        if (MainActivity.front == null) {
            MainActivity.pending = cmd;
            Intent open = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                startActivity(open);
            } catch (Exception ignored) {
            }
        } else {
            MainActivity.command(cmd);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        foregrounded = false;
        playing = false;
        tick.removeCallbacks(ticker);
        abandonFocus();
        if (noisyRegistered) {
            try { unregisterReceiver(noisy); } catch (Exception ignored) {}
            noisyRegistered = false;
        }
        if (player != null) {
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        if (session != null) {
            session.setActive(false);
            session.release();
            session = null;
        }
        MiniPlayerWidget.push(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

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
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Foreground media service: notification, lock-screen session, audio focus,
 * noisy (unplug) handling, and tick to the WebView clock.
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

    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focusReq;
    private final Handler tick = new Handler(Looper.getMainLooper());
    private boolean noisyRegistered;
    private boolean foregrounded;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (player != null) {
                try {
                    position = player.getCurrentPosition();
                    duration = player.getDuration();
                    playing = player.isPlaying();
                } catch (Exception e) {
                    playing = false;
                }
                MainActivity.clock(position, duration, playing);
            }
            tick.postDelayed(this, 500);
        }
    };

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pausePlayer();
                MainActivity.command("pause");
            }
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pausePlayer();
            MainActivity.command("pause");
        }
    };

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
        } catch (Exception e) {
            try { c.startService(i); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        session = new MediaSession(this, "Elohim777");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { dispatch("play"); }
            @Override public void onPause() { dispatch("pause"); }
            @Override public void onSkipToNext() { dispatch("next"); }
            @Override public void onSkipToPrevious() { dispatch("prev"); }
            @Override public void onSeekTo(long pos) {
                if (player != null) {
                    try { player.seekTo((int) pos); } catch (Exception ignored) {}
                }
                MainActivity.command("seek:" + pos);
            }
        });
        session.setActive(true);
        tick.post(ticker);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            ensureForeground();
            return START_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_OPEN.equals(action)) {
            String uri = intent.getStringExtra("uri");
            String t = intent.getStringExtra("title");
            if (t != null && !t.isEmpty()) title = t;
            boolean start = intent.getBooleanExtra("start", true);
            openUri(uri, start);
        } else if (ACTION_PLAY.equals(action)) {
            resumePlayer();
        } else if (ACTION_PAUSE.equals(action)) {
            pausePlayer();
        } else if (ACTION_TOGGLE.equals(action)) {
            if (playing) pausePlayer(); else resumePlayer();
        } else if (ACTION_NEXT.equals(action)) {
            dispatch("next");
        } else if (ACTION_PREV.equals(action)) {
            dispatch("prev");
        } else if (ACTION_SEEK.equals(action)) {
            long pos = intent.getLongExtra("pos", 0);
            if (player != null) {
                try { player.seekTo((int) pos); } catch (Exception ignored) {}
            }
        } else if (ACTION_STATE.equals(action)) {
            playing = intent.getBooleanExtra("playing", false);
            String t = intent.getStringExtra("title");
            if (t != null && !t.isEmpty()) title = t;
            position = intent.getLongExtra("pos", position);
            duration = intent.getLongExtra("dur", duration);
            updateSession();
            ensureForeground();
        }
        ensureForeground();
        return START_STICKY;
    }

    private void openUri(String uri, boolean start) {
        if (uri == null || uri.isEmpty()) return;
        releasePlayer();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            player.setDataSource(this, Uri.parse(uri));
            player.setOnPreparedListener(mp -> {
                duration = mp.getDuration();
                if (start) {
                    requestFocus();
                    mp.start();
                    playing = true;
                    registerNoisy();
                }
                updateSession();
                ensureForeground();
            });
            player.setOnCompletionListener(mp -> {
                playing = false;
                updateSession();
                ensureForeground();
                dispatch("ended");
            });
            player.setOnErrorListener((mp, what, extra) -> {
                playing = false;
                updateSession();
                return true;
            });
            player.prepareAsync();
        } catch (Exception e) {
            playing = false;
            releasePlayer();
        }
    }

    private void resumePlayer() {
        if (player == null) {
            dispatch("play");
            return;
        }
        try {
            requestFocus();
            player.start();
            playing = true;
            registerNoisy();
        } catch (Exception e) {
            playing = false;
        }
        updateSession();
        ensureForeground();
    }

    private void pausePlayer() {
        if (player != null) {
            try { player.pause(); } catch (Exception ignored) {}
        }
        playing = false;
        abandonFocus();
        updateSession();
        ensureForeground();
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        playing = false;
    }

    private void requestFocus() {
        if (audio == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusReq == null) {
                focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setOnAudioFocusChangeListener(focusListener)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .build();
            }
            audio.requestAudioFocus(focusReq);
        } else {
            audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN);
        }
    }

    private void abandonFocus() {
        if (audio == null) return;
        if (Build.VERSION.SDK_INT >= 26 && focusReq != null) {
            audio.abandonAudioFocusRequest(focusReq);
        } else {
            audio.abandonAudioFocus(focusListener);
        }
    }

    private void registerNoisy() {
        if (noisyRegistered) return;
        try {
            registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyRegistered = true;
        } catch (Exception ignored) {}
    }

    private void updateSession() {
        if (session == null) return;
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
                .setState(state, position, playing ? 1f : 0f)
                .build());
    }

    private void ensureForeground() {
        Notification n = buildNotification();
        if (!foregrounded) {
            startForeground(NOTIF_ID, n);
            foregrounded = true;
            running = true;
        } else {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIF_ID, n);
        }
        MiniPlayerWidget.push(this);
        MixerWidget.push(this);
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Playback",
                    NotificationManager.IMPORTANCE_LOW);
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
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()))
                .addAction(android.R.drawable.ic_media_previous, "Previous",
                        servicePi(ACTION_PREV, 2))
                .addAction(playIcon, playLabel, servicePi(playAction, 3))
                .addAction(android.R.drawable.ic_media_next, "Next",
                        servicePi(ACTION_NEXT, 4))
                .build();
    }

    private PendingIntent servicePi(String action, int code) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void dispatch(String cmd) {
        if (MainActivity.alive) {
            MainActivity.command(cmd);
        } else {
            MainActivity.pending = cmd;
            Intent open = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                startActivity(open);
            } catch (Exception ignored) {}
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
        MixerWidget.push(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

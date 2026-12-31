package com.elohim777.gallery;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

/** Full video player. Audio mixes, so split screen does not cut the other app's sound. */
public class PlayerActivity extends Activity {
    private ExoPlayer player;
    private Uri uri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        PlayerView view = new PlayerView(this);
        view.setShowNextButton(false);
        view.setShowPreviousButton(false);
        setContentView(view);
        uri = getIntent().getData();
        boolean loop = getIntent().getBooleanExtra("loop", false);
        long resume = getIntent().getLongExtra("pos", 0);
        if (resume <= 0 && uri != null) {
            resume = getSharedPreferences("gallery", MODE_PRIVATE).getLong(key(uri), 0);
        }
        player = new ExoPlayer.Builder(this).build();
        AudioAttributes audio = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();
        player.setAudioAttributes(audio, false);
        if (loop) player.setRepeatMode(Player.REPEAT_MODE_ONE);
        view.setPlayer(player);
        if (uri != null) {
            player.setMediaItem(MediaItem.fromUri(uri));
            player.prepare();
            if (resume > 0) player.seekTo(resume);
            player.play();
        }
    }

    private void remember() {
        if (player == null || uri == null) return;
        long pos = player.getCurrentPosition();
        getSharedPreferences("gallery", MODE_PRIVATE).edit().putLong(key(uri), pos).apply();
    }

    private static String key(Uri uri) {
        return "pos:" + uri;
    }

    @Override
    protected void onStop() {
        remember();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        remember();
        if (player != null) player.release();
        super.onDestroy();
    }
}

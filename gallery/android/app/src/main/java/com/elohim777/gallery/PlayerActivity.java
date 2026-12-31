package com.elohim777.gallery;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;

/** Video player. Next and previous, earpiece, and a window over other apps. */
public class PlayerActivity extends Activity {
    private ExoPlayer player;
    private PlayerView screen;
    private AudioManager audio;
    private boolean earpiece;
    private boolean leavingToFloat;
    private TextView title;
    private ArrayList<String> uris = new ArrayList<>();
    private ArrayList<String> names = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        stopService(new Intent(this, FloatService.class));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        uris = getIntent().getStringArrayListExtra("uris");
        names = getIntent().getStringArrayListExtra("names");
        if (uris == null) uris = new ArrayList<>();
        if (names == null) names = new ArrayList<>();
        if (uris.isEmpty() && getIntent().getData() != null) uris.add(getIntent().getData().toString());
        int index = getIntent().getIntExtra("index", 0);
        earpiece = getIntent().getBooleanExtra("earpiece", false);
        if (index < 0 || index >= uris.size()) index = 0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(12, 18, 12, 8);
        Button back = chip("Back");
        back.setOnClickListener(v -> finish());
        title = new TextView(this);
        title.setTextColor(0xFFF6E7DB);
        title.setTextSize(15);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(16, 0, 16, 0);
        LinearLayout.LayoutParams grow = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        Button ear = chip("Ear");
        ear.setOnClickListener(v -> {
            earpiece = !earpiece;
            routeAudio();
            ear.setText(earpiece ? "Ear on" : "Ear");
        });
        if (earpiece) ear.setText("Ear on");
        Button over = chip("Over");
        over.setOnClickListener(v -> floatAway());
        Button fill = chip("Fill");
        fill.setOnClickListener(v -> {
            boolean zoom = screen.getResizeMode() != AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
            screen.setResizeMode(zoom ? AspectRatioFrameLayout.RESIZE_MODE_ZOOM : AspectRatioFrameLayout.RESIZE_MODE_FIT);
            fill.setText(zoom ? "Fit" : "Fill");
        });
        bar.addView(back);
        bar.addView(title, grow);
        bar.addView(ear);
        bar.addView(fill);
        bar.addView(over);
        root.addView(bar);

        PlayerView view = new PlayerView(this);
        screen = view;
        view.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        view.setShowNextButton(true);
        view.setShowPreviousButton(true);
        view.setShowSubtitleButton(true);
        LinearLayout.LayoutParams stretch = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(view, stretch);
        setContentView(root);

        java.util.ArrayList<MediaItem> items = new java.util.ArrayList<>();
        for (int i = 0; i < uris.size(); i++) {
            String name = names != null && i < names.size() ? names.get(i) : "Video";
            items.add(new MediaItem.Builder()
                    .setUri(Uri.parse(uris.get(i)))
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(name).build())
                    .build());
        }
        boolean loop = getIntent().getBooleanExtra("loop", false);
        player = new ExoPlayer.Builder(this).build();
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();
        player.setAudioAttributes(attrs, false);
        player.setRepeatMode(loop ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        player.addListener(new Player.Listener() {
            @Override
            public void onMediaItemTransition(MediaItem item, int reason) {
                CharSequence text = item == null || item.mediaMetadata.title == null ? "Video" : item.mediaMetadata.title;
                title.setText(text);
            }
        });
        view.setPlayer(player);
        if (!items.isEmpty()) {
            long resume = 0;
            if (index < uris.size()) {
                resume = getSharedPreferences("gallery", MODE_PRIVATE).getLong("pos:" + uris.get(index), 0);
            }
            player.setMediaItems(items, index, Math.max(0, resume));
            title.setText(names != null && index < names.size() ? names.get(index) : "Video");
            player.prepare();
            player.play();
        }
        routeAudio();
    }

    private Button chip(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(0xFF9EB7E2);
        b.setBackgroundColor(0x00000000);
        return b;
    }

    private void routeAudio() {
        if (audio == null) audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio == null) return;
        if (earpiece) {
            audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
            audio.setSpeakerphoneOn(false);
        } else {
            audio.setSpeakerphoneOn(true);
            audio.setMode(AudioManager.MODE_NORMAL);
        }
    }

    private void floatAway() {
        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (player == null || uris.isEmpty()) return;
        Intent svc = new Intent(this, FloatService.class);
        svc.putStringArrayListExtra("uris", uris);
        svc.putStringArrayListExtra("names", names);
        svc.putExtra("index", player.getCurrentMediaItemIndex());
        svc.putExtra("pos", player.getCurrentPosition());
        leavingToFloat = true;
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
        finish();
    }

    private void enterOver() {
        floatAway();
    }

    private void remember() {
        if (player == null) return;
        MediaItem item = player.getCurrentMediaItem();
        if (item == null || item.localConfiguration == null) return;
        getSharedPreferences("gallery", MODE_PRIVATE)
                .edit()
                .putLong("pos:" + item.localConfiguration.uri, player.getCurrentPosition())
                .apply();
    }

    @Override
    protected void onStop() {
        remember();
        if (!leavingToFloat && player != null) player.pause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        remember();
        if (audio != null) {
            audio.setSpeakerphoneOn(true);
            audio.setMode(AudioManager.MODE_NORMAL);
        }
        if (player != null) player.release();
        super.onDestroy();
    }
}

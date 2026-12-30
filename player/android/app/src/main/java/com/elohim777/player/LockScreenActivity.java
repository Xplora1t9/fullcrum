package com.elohim777.player;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Player shown on the lock screen: twin suns, a watch hand, and the transport. */
public class LockScreenActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WatchFace watch;
    private TextView clock;
    private TextView date;
    private TextView title;
    private TextView artist;
    private TextView elapsed;
    private TextView remain;
    private SeekBar seek;
    private ImageButton play;
    private boolean dragging;
    private boolean overLock;
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, MMM d", Locale.getDefault());

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            paint();
            ui.postDelayed(this, 50);
        }
    };

    private final BroadcastReceiver unlock = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (overLock) finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(false);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        overLock = km != null && km.isKeyguardLocked();

        int pad = dp(28);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, dp(48), pad, dp(24));
        root.setBackgroundColor(0xFF070B14);

        clock = label(64, 0xFFE8E2D4);
        date = label(14, 0xFF8A8175);
        watch = new WatchFace(this);
        title = label(22, 0xFFE8E2D4);
        title.setMaxLines(2);
        artist = label(14, 0xFF7DD3E0);
        elapsed = label(12, 0xFF8A8175);
        remain = label(12, 0xFF8A8175);

        seek = new SeekBar(this);
        seek.setMax(1000);
        if (Build.VERSION.SDK_INT >= 21 && seek.getProgressDrawable() != null) {
            seek.getProgressDrawable().setTint(0xFFE8A33D);
        }
        if (Build.VERSION.SDK_INT >= 21 && seek.getThumb() != null) {
            seek.getThumb().setTint(0xFFE8A33D);
        }
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                long dur = PlaybackService.duration;
                if (dur > 0) elapsed.setText(fmt(dur * progress / 1000));
            }
            @Override
            public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                long dur = PlaybackService.duration;
                if (dur > 0) PlaybackService.seek(LockScreenActivity.this, dur * bar.getProgress() / 1000);
            }
        });

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        remain.setGravity(Gravity.END);
        times.addView(remain, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        ImageButton prev = transport(android.R.drawable.ic_media_previous, "Previous");
        play = transport(android.R.drawable.ic_media_play, "Play");
        ImageButton next = transport(android.R.drawable.ic_media_next, "Next");
        prev.setOnClickListener(v -> PlaybackService.command(this, PlaybackService.ACTION_PREV));
        play.setOnClickListener(v -> PlaybackService.command(this, PlaybackService.ACTION_TOGGLE));
        next.setOnClickListener(v -> PlaybackService.command(this, PlaybackService.ACTION_NEXT));
        row.addView(prev);
        row.addView(play);
        row.addView(next);

        TextView close = label(13, 0xFF8A8175);
        close.setText("CLOSE TO UNLOCK");
        close.setLetterSpacing(0.18f);
        close.setPadding(dp(16), dp(18), dp(16), dp(8));
        close.setOnClickListener(v -> finish());

        root.addView(clock);
        root.addView(date);
        LinearLayout.LayoutParams watchLp = new LinearLayout.LayoutParams(dp(280), dp(280));
        watchLp.topMargin = dp(12);
        watchLp.bottomMargin = dp(8);
        root.addView(watch, watchLp);
        root.addView(title, wide());
        root.addView(artist, wide());
        root.addView(seek, wide());
        root.addView(times, wide());
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(18);
        root.addView(row, rowLp);
        root.addView(close);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xFF070B14);
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(frame);

        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unlock, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(unlock, filter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(frame);
        ui.post(frame);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(frame);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(frame);
        try { unregisterReceiver(unlock); } catch (Exception ignored) {}
        super.onDestroy();
    }

    private void paint() {
        Date now = new Date();
        clock.setText(timeFmt.format(now));
        date.setText(dateFmt.format(now));
        String t = PlaybackService.title;
        title.setText(t == null || t.isEmpty() ? "Elohim 777" : t);
        String a = PlaybackService.artist;
        artist.setText(a == null || a.isEmpty() ? "Elohim 777" : a);
        long dur = Math.max(0, PlaybackService.duration);
        long pos = Math.max(0, PlaybackService.position);
        if (!dragging && dur > 0) seek.setProgress((int) Math.min(1000, pos * 1000 / dur));
        elapsed.setText(fmt(pos));
        remain.setText(fmt(dur));
        play.setImageResource(PlaybackService.playing
                ? android.R.drawable.ic_media_pause
                : android.R.drawable.ic_media_play);
        watch.setSong(dur == 0 ? 0f : (float) pos / (float) dur);
        watch.invalidate();
    }

    private TextView label(int sp, int color) {
        TextView v = new TextView(this);
        v.setTextColor(color);
        v.setTextSize(sp);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private LinearLayout.LayoutParams wide() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        return lp;
    }

    private ImageButton transport(int icon, String name) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(name);
        b.setColorFilter(0xFFE8E2D4);
        b.setBackground(ring());
        b.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(72), dp(72));
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable ring() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0xFF101828);
        d.setStroke(dp(1), 0xFFE8A33D);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Twin suns with a watch hand that sweeps once a minute, plus the song as an arc. */
    public static final class WatchFace extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float song;

        public WatchFace(Context context) {
            super(context);
        }

        void setSong(float fraction) {
            song = Math.max(0f, Math.min(1f, fraction));
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) * 0.92f;
            long now = System.currentTimeMillis();
            float sec = (now % 60000) / 60000f;
            float min = (now / 60000 % 60) / 60f + sec / 60f;
            float hour = ((now / 3600000 % 12) / 12f) + min / 12f;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF070B14);
            c.drawCircle(cx, cy, r, paint);

            float sun = r * 0.34f;
            paint.setColor(0x55E8A33D);
            c.drawCircle(cx - sun * 0.7f, cy, sun * 1.35f, paint);
            paint.setColor(0x557DD3E0);
            c.drawCircle(cx + sun * 0.7f, cy, sun * 1.35f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(r * 0.018f);
            paint.setColor(0xFFE8A33D);
            c.drawCircle(cx - sun * 0.7f, cy, sun, paint);
            paint.setColor(0xFF7DD3E0);
            c.drawCircle(cx + sun * 0.7f, cy, sun, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFF6DE);
            c.drawCircle(cx - sun * 0.7f, cy, sun * 0.18f, paint);
            paint.setColor(0xFFF3FBFF);
            c.drawCircle(cx + sun * 0.7f, cy, sun * 0.18f, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 60; i++) {
                double a = Math.toRadians(i * 6 - 90);
                boolean hourTick = i % 5 == 0;
                float inner = r * (hourTick ? 0.78f : 0.86f);
                paint.setStrokeWidth(hourTick ? r * 0.02f : r * 0.008f);
                paint.setColor(hourTick ? 0xFFE8A33D : 0x66E8E2D4);
                c.drawLine(
                        cx + (float) Math.cos(a) * inner, cy + (float) Math.sin(a) * inner,
                        cx + (float) Math.cos(a) * (r * 0.94f), cy + (float) Math.sin(a) * (r * 0.94f), paint);
            }

            paint.setColor(0x88E8A33D);
            paint.setStrokeWidth(r * 0.03f);
            c.drawArc(cx - r * 0.72f, cy - r * 0.72f, cx + r * 0.72f, cy + r * 0.72f,
                    -90, song * 360f, false, paint);

            hand(c, cx, cy, hour, r * 0.42f, r * 0.045f, 0xFFE8E2D4);
            hand(c, cx, cy, min, r * 0.62f, r * 0.03f, 0xFFE8E2D4);
            hand(c, cx, cy, sec, r * 0.72f, r * 0.012f, 0xFFE8A33D);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFE8A33D);
            c.drawCircle(cx, cy, r * 0.035f, paint);
        }

        private void hand(Canvas c, float cx, float cy, float turns, float length, float width, int color) {
            double a = Math.toRadians(turns * 360f - 90f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(width);
            paint.setColor(color);
            c.drawLine(cx, cy, cx + (float) Math.cos(a) * length, cy + (float) Math.sin(a) * length, paint);
        }
    }
}

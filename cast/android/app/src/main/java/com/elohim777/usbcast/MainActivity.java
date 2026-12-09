package com.elohim777.usbcast;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Random;

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 7;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView cableView;
    private TextView pinView;
    private TextView addressView;
    private TextView stateView;
    private Button startButton;
    private int longSide = 720;
    private int fps = 12;
    private String pin = "";
    private boolean cableOn;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            cableOn = intent != null && intent.getBooleanExtra("connected", false);
            refresh();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 3);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF140E0C);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        root.addView(title("ELOHIM 777 CAST"));
        root.addView(body("Watch this phone on the computer. A USB-C cable and a normal USB-A cable both work, as long as the cable can carry data."));

        cableView = body("");
        root.addView(cableView);

        root.addView(label("Picture"));
        LinearLayout sizes = row();
        Button fast = choice("Faster");
        Button clear = choice("Clearer");
        fast.setOnClickListener(v -> { longSide = 720; fps = 12; mark(fast, clear); });
        clear.setOnClickListener(v -> { longSide = 1080; fps = 8; mark(clear, fast); });
        mark(fast, clear);
        sizes.addView(weighted(fast));
        sizes.addView(weighted(clear));
        root.addView(sizes);

        startButton = choice("Start casting");
        stylePrimary(startButton);
        startButton.setOnClickListener(v -> begin());
        root.addView(startButton);

        Button stop = choice("Stop");
        stop.setOnClickListener(v -> stopService(new Intent(this, CastService.class)));
        root.addView(stop);

        pinView = title("------");
        pinView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        pinView.setLetterSpacing(0.18f);
        root.addView(label("PIN for the computer"));
        root.addView(pinView);

        stateView = body("");
        addressView = body("");
        root.addView(stateView);
        root.addView(addressView);

        root.addView(label("On the computer"));
        root.addView(body("Install ELOHIM 777 CAST, plug in the cable, type this PIN, and press Auto-detect. Or turn on USB tethering and open the address shown above in the viewer."));

        LinearLayout settings = row();
        Button debug = choice("USB debugging");
        debug.setOnClickListener(v -> openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        Button tether = choice("USB tethering");
        tether.setOnClickListener(v -> openTether());
        settings.addView(weighted(debug));
        settings.addView(weighted(tether));
        root.addView(settings);

        setContentView(scroll);
    }

    private void begin() {
        if (!CastService.isRunning()) {
            pin = String.format("%06d", new Random().nextInt(1_000_000));
        } else {
            pin = CastService.pin();
        }
        refresh();
        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(manager.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            stateView.setText("Screen capture was not allowed.");
            return;
        }
        Intent svc = new Intent(this, CastService.class);
        svc.putExtra(CastService.EXTRA_CODE, resultCode);
        svc.putExtra(CastService.EXTRA_DATA, data);
        svc.putExtra(CastService.EXTRA_PIN, pin);
        svc.putExtra(CastService.EXTRA_LONG, longSide);
        svc.putExtra(CastService.EXTRA_FPS, fps);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
        refresh();
    }

    private void refresh() {
        boolean on = CastService.isRunning();
        cableView.setText(cableOn
                ? "Cable connected. USB-C and USB-A are both fine."
                : "Plug in a USB-C or USB-A data cable. A charge-only cable will not work.");
        if (on) {
            pin = CastService.pin();
            pinView.setText(pin);
            stateView.setText("Casting. Keep this phone unlocked. Banking apps and some video apps stay black.");
            startButton.setText("Casting");
        } else {
            if (pin.isEmpty()) pinView.setText("------");
            stateView.setText("Not casting.");
            startButton.setText("Start casting");
        }
        String ip = NetUtil.usbIpv4();
        if (ip != null) {
            addressView.setText("USB tether address\nhttp://" + ip + ":8777");
        } else {
            addressView.setText("No tether address yet. Auto-detect on the computer uses the cable directly, so tethering is optional.");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter("android.hardware.usb.action.USB_STATE");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_EXPORTED);
        else registerReceiver(usbReceiver, filter);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        try { unregisterReceiver(usbReceiver); } catch (Exception ignored) { }
        super.onPause();
    }

    private void openSettings(String action) {
        try { startActivity(new Intent(action)); } catch (Exception ignored) { }
    }

    private void openTether() {
        try {
            Intent intent = new Intent();
            intent.setClassName("com.android.settings", "com.android.settings.TetherSettings");
            startActivity(intent);
        } catch (Exception e) {
            openSettings(Settings.ACTION_WIRELESS_SETTINGS);
        }
    }

    private void mark(Button on, Button off) {
        stylePrimary(on);
        styleGhost(off);
    }

    private TextView title(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xFFF4EADF);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        view.setTypeface(Typeface.SERIF);
        view.setPadding(0, dp(4), 0, dp(6));
        return view;
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text.toUpperCase());
        view.setTextColor(0xFFE7A15A);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        view.setLetterSpacing(0.12f);
        view.setPadding(0, dp(16), 0, dp(6));
        return view;
    }

    private TextView body(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xFFB7A394);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        view.setPadding(0, dp(4), 0, dp(4));
        return view;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);
        return row;
    }

    private Button weighted(Button button) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(dp(8));
        button.setLayoutParams(lp);
        return button;
    }

    private Button choice(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        styleGhost(button);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        button.setLayoutParams(lp);
        return button;
    }

    private void stylePrimary(Button button) {
        button.setBackgroundColor(0xFFE7A15A);
        button.setTextColor(0xFF1A120E);
    }

    private void styleGhost(Button button) {
        button.setBackgroundColor(0xFF241814);
        button.setTextColor(0xFFF4EADF);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

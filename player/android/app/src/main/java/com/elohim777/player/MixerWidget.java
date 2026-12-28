package com.elohim777.player;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen mixer meters: title + L/R level bars that move while music plays. */
public class MixerWidget extends AppWidgetProvider {

    static void push(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        ComponentName me = new ComponentName(context, MixerWidget.class);
        int[] ids = mgr.getAppWidgetIds(me);
        if (ids == null || ids.length == 0) return;
        mgr.updateAppWidget(ids, views(context));
    }

    private static RemoteViews views(Context context) {
        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_mixer);
        String title = PlaybackService.title == null ? "Elohim 777" : PlaybackService.title;
        v.setTextViewText(R.id.mx_title, title);
        v.setTextViewText(R.id.mx_state, PlaybackService.playing ? "LIVE" : "IDLE");

        int level = 12;
        if (PlaybackService.playing) {
            long t = System.currentTimeMillis() / 180L;
            level = 25 + (int) ((Math.sin(t / 3.0) * 0.5 + 0.5) * 55)
                    + (int) ((Math.sin(t / 5.0 + 1.2) * 0.5 + 0.5) * 20);
            if (level > 100) level = 100;
        }
        int levelR = level;
        if (PlaybackService.playing) {
            long t = System.currentTimeMillis() / 160L;
            levelR = 20 + (int) ((Math.sin(t / 2.7 + 0.8) * 0.5 + 0.5) * 60)
                    + (int) ((Math.sin(t / 4.1) * 0.5 + 0.5) * 20);
            if (levelR > 100) levelR = 100;
        }
        v.setProgressBar(R.id.mx_l, 100, level, false);
        v.setProgressBar(R.id.mx_r, 100, levelR, false);

        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        v.setOnClickPendingIntent(R.id.mx_root, PendingIntent.getActivity(context, 31, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setOnClickPendingIntent(R.id.mx_toggle,
                command(context, PlaybackService.ACTION_TOGGLE, 32));
        return v;
    }

    private static PendingIntent command(Context context, String action, int code) {
        Intent i = new Intent(context, PlaybackService.class).setAction(action);
        return PendingIntent.getService(context, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] ids) {
        mgr.updateAppWidget(ids, views(context));
    }
}

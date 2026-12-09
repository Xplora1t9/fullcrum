package com.elohim777.player;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen mini player. Buttons talk to {@link PlaybackService}. */
public class MiniPlayerWidget extends AppWidgetProvider {

    static void push(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        ComponentName me = new ComponentName(context, MiniPlayerWidget.class);
        int[] ids = mgr.getAppWidgetIds(me);
        if (ids == null || ids.length == 0) return;
        RemoteViews views = views(context);
        mgr.updateAppWidget(ids, views);
    }

    private static RemoteViews views(Context context) {
        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_mini);
        String title = PlaybackService.title == null ? "Elohim 777" : PlaybackService.title;
        v.setTextViewText(R.id.w_title, title);
        v.setImageViewResource(R.id.w_play,
                PlaybackService.playing ? R.drawable.ic_w_pause : R.drawable.ic_w_play);
        v.setOnClickPendingIntent(R.id.w_prev, command(context, PlaybackService.ACTION_PREV, 21));
        v.setOnClickPendingIntent(R.id.w_play, command(context, PlaybackService.ACTION_TOGGLE, 22));
        v.setOnClickPendingIntent(R.id.w_next, command(context, PlaybackService.ACTION_NEXT, 23));
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        v.setOnClickPendingIntent(R.id.w_title, PendingIntent.getActivity(context, 24, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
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

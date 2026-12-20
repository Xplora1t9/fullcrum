package com.elohim777.monitor;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen pager. The desk writes the latest world-changing headline here. */
public class PagerWidget extends AppWidgetProvider {
    static void push(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, PagerWidget.class));
        if (ids == null || ids.length == 0) return;
        mgr.updateAppWidget(ids, views(context));
    }

    private static RemoteViews views(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_pager);
        String title = context.getSharedPreferences("elohim", Context.MODE_PRIVATE)
                .getString("pagerTitle", "Waiting for a world-changing story.");
        if (title == null || title.isEmpty()) title = "Waiting for a world-changing story.";
        views.setTextViewText(R.id.pager_title, title);
        Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        views.setOnClickPendingIntent(R.id.pager_title, PendingIntent.getActivity(
                context, 7, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return views;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        manager.updateAppWidget(ids, views(context));
    }
}

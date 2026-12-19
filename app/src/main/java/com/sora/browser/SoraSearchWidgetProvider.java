package com.sora.browser;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Liquid Glass home-screen search widget (4x1 / 5x1 resizable pill).
 *  S = Sora Home, center = omnibox focus + keyboard, right = voice/lens/incognito. */
public class SoraSearchWidgetProvider extends AppWidgetProvider {
    @Override public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) {
            try {
                RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_sora_search);
                rv.setOnClickPendingIntent(R.id.widgetS, action(ctx, "home", 101));
                rv.setOnClickPendingIntent(R.id.widgetSearch, action(ctx, "focus_search", 102));
                rv.setOnClickPendingIntent(R.id.widgetVoice, action(ctx, "voice", 103));
                rv.setOnClickPendingIntent(R.id.widgetLens, action(ctx, "lens", 104));
                rv.setOnClickPendingIntent(R.id.widgetIncognito, action(ctx, "incognito", 105));
                mgr.updateAppWidget(id, rv);
            } catch (Exception ignored) {}
        }
    }
    private PendingIntent action(Context ctx, String act, int code) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setAction("com.sora.browser.WIDGET." + act);
        i.putExtra("sora_action", act);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}

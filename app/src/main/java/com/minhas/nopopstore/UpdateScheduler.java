package com.minhas.nopopstore;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

/**
 * Daily update check via inexact AlarmManager (no WorkManager dependency).
 * Honest limits: Android may defer the alarm (Doze / OEM battery savers),
 * and notifications need the user's POST_NOTIFICATIONS permission on
 * Android 13+. It is a best-effort once-a-day check, not instant push.
 */
public class UpdateScheduler {
    public static final String PREFS = "nopop_store";
    public static final String KEY_NOTIFICATIONS = "notifications_enabled";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    public static boolean notificationsEnabled(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_NOTIFICATIONS, true);
    }

    public static void setNotificationsEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_NOTIFICATIONS, enabled).apply();
        if (enabled) schedule(ctx); else cancel(ctx);
    }

    public static void schedule(Context ctx) {
        if (!notificationsEnabled(ctx)) return;
        // Do not reset the alarm on every app open (that postponed it forever).
        if (pendingIntent(ctx, true) != null) return;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pendingIntent(ctx, false);
        long first = SystemClock.elapsedRealtime() + 6L * 60 * 60 * 1000;
        // Inexact repeating: no exact-alarm permission needed, battery friendly.
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, first, DAY_MS, pi);
    }

    public static void cancel(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = pendingIntent(ctx, false);
        if (am != null) am.cancel(pi);
        pi.cancel(); // so re-enabling can schedule again
    }

    private static PendingIntent pendingIntent(Context ctx, boolean noCreate) {
        Intent i = new Intent(ctx, UpdateCheckReceiver.class);
        int flags = noCreate ? PendingIntent.FLAG_NO_CREATE
                             : PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, 42, i, flags);
    }
}

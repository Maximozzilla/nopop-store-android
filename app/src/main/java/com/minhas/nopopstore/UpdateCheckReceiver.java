package com.minhas.nopopstore;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Once-a-day background check: fetch the public catalogue, compare with
 * installed NoPop app versions, notify about updates / new apps.
 * Best-effort only (inexact alarm, OEM battery limits, notification
 * permission) — the store UI always re-checks live on open.
 */
public class UpdateCheckReceiver extends BroadcastReceiver {
    public static final String CATALOGUE_URL = "https://maximozzilla.github.io/nopop/catalogue.json";
    private static final String CHANNEL_ID = "nopop_updates";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!UpdateScheduler.notificationsEnabled(context)) return;
        final Context ctx = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override public void run() {
                try { check(ctx); } catch (Exception ignored) { }
                pending.finish();
            }
        }).start();
    }

    static void check(Context ctx) throws Exception {
        String json = fetch(CATALOGUE_URL + "?t=" + System.currentTimeMillis());
        // Save for instant render next time the store opens.
        ctx.getSharedPreferences(UpdateScheduler.PREFS, Context.MODE_PRIVATE)
                .edit().putString("saved_catalogue", json).apply();
        JSONObject root = new JSONObject(json);
        JSONArray apps = root.getJSONArray("apps");
        SharedPreferences prefs = ctx.getSharedPreferences(UpdateScheduler.PREFS, Context.MODE_PRIVATE);
        String lastSeen = prefs.getString("last_catalogue_names", "");
        List<String> updates = new ArrayList<>();
        List<String> fresh = new ArrayList<>();
        StringBuilder names = new StringBuilder();
        PackageManager pm = ctx.getPackageManager();

        for (int i = 0; i < apps.length(); i++) {
            JSONObject a = apps.getJSONObject(i);
            String name = a.optString("name");
            String pkg = a.optString("pkg");
            String version = a.optString("version").replace("v", "");
            names.append(name).append('|');
            if (pkg.isEmpty()) continue;
            String installed = null;
            try {
                PackageInfo info = pm.getPackageInfo(pkg, 0);
                installed = info.versionName;
            } catch (PackageManager.NameNotFoundException ignored) { }
            if (installed != null && compareVersions(version, installed) > 0) {
                updates.add(name + " " + a.optString("version"));
            } else if (installed == null && !pkg.equals(ctx.getPackageName()) && !lastSeen.isEmpty() && !lastSeen.contains(name + "|")) {
                fresh.add(name);
            }
        }
        prefs.edit().putString("last_catalogue_names", names.toString()).apply();
        if (updates.isEmpty() && fresh.isEmpty()) return;

        String title;
        String text;
        if (!updates.isEmpty()) {
            title = updates.size() == 1 ? "Update available" : updates.size() + " updates available";
            text = join(updates) + " — tap to update in NoPop Store.";
        } else {
            title = fresh.size() == 1 ? "New on NoPop" : fresh.size() + " new NoPop apps";
            text = join(fresh) + " — free and ad-free, tap to see.";
        }
        notify(ctx, title, text);
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size() && i < 3; i++) {
            if (i > 0) sb.append(", ");
            sb.append(items.get(i));
        }
        if (items.size() > 3) sb.append(" and ").append(items.size() - 3).append(" more");
        return sb.toString();
    }

    private static void notify(Context ctx, String title, String text) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "NoPop updates", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("New NoPop apps and updates for apps you have");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, 7, open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try { nm.notify(1001, n); } catch (SecurityException ignored) { }
    }

    static String fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "NoPopStore/1.2");
        c.setRequestProperty("Cache-Control", "no-cache");
        c.setUseCaches(false);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    /** Numeric dotted-version compare: >0 if a is newer than b. */
    static int compareVersions(String a, String b) {
        String[] pa = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] pb = b.replaceAll("[^0-9.]", "").split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length && !pa[i].isEmpty() ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && !pb[i].isEmpty() ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return va - vb;
        }
        return 0;
    }
}

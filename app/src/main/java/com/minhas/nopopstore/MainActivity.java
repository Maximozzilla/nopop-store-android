package com.minhas.nopopstore;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * NoPop Store: WebView catalogue UI + native bridge for installed-version
 * checks, APK download/install, and update-notification settings.
 */
public class MainActivity extends Activity {
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UpdateScheduler.schedule(this);
        // Ask once for notification permission (background update alerts).
        android.content.SharedPreferences prefs =
                getSharedPreferences(UpdateScheduler.PREFS, MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33
                && !prefs.getBoolean("notif_asked", false)
                && UpdateScheduler.notificationsEnabled(this)) {
            prefs.edit().putBoolean("notif_asked", true).apply();
            requestPermissions(new String[]{
                    "android.permission.POST_NOTIFICATIONS"}, 5);
        }

        webView = new WebView(this);
        webView.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.setWebViewClient(new WebViewClient());
        webView.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        webView.addJavascriptInterface(new Bridge(), "NoPopNative");

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onBackPressed() {
        // Let the page close its detail sheet first.
        webView.evaluateJavascript(
                "window.__nopopBack ? window.__nopopBack() : false",
                new android.webkit.ValueCallback<String>() {
                    @Override public void onReceiveValue(String value) {
                        if (!"true".equals(value)) finish();
                    }
                });
    }

    @Override protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            // Refresh installed states after returning from the installer.
            webView.evaluateJavascript(
                    "window.__nopopRefreshInstalled && window.__nopopRefreshInstalled()", null);
        }
    }

    @Override protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (webView != null) { webView.destroy(); webView = null; }
        super.onDestroy();
    }

    private void js(String script) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (webView != null) webView.evaluateJavascript(script, null);
            }
        });
    }

    public class Bridge {
        /** JSON map of package -> installed versionName (only installed ones). */
        @JavascriptInterface
        public String getInstalledVersions(String packagesCsv) {
            JSONObject out = new JSONObject();
            PackageManager pm = getPackageManager();
            for (String pkg : packagesCsv.split(",")) {
                pkg = pkg.trim();
                if (pkg.isEmpty()) continue;
                try {
                    PackageInfo info = pm.getPackageInfo(pkg, 0);
                    out.put(pkg, info.versionName == null ? "" : info.versionName);
                } catch (Exception ignored) { }
            }
            return out.toString();
        }

        /** Catalogue saved by the background check, for instant render. */
        @JavascriptInterface
        public String getSavedCatalogue() {
            return getSharedPreferences(UpdateScheduler.PREFS, MODE_PRIVATE)
                    .getString("saved_catalogue", "");
        }

        @JavascriptInterface
        public boolean canInstallPackages() {
            if (Build.VERSION.SDK_INT >= 26) {
                return getPackageManager().canRequestPackageInstalls();
            }
            return true;
        }

        @JavascriptInterface
        public void openInstallSettings() {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this,
                        "Open Settings → Apps → NoPop Store → Install unknown apps",
                        Toast.LENGTH_LONG).show();
            }
        }

        @JavascriptInterface
        public void openApp(String pkg) {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) startActivity(i);
            else Toast.makeText(MainActivity.this, "App not found", Toast.LENGTH_SHORT).show();
        }

        @JavascriptInterface
        public void openUrl(String url) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (Exception ignored) { }
        }

        @JavascriptInterface
        public boolean getNotificationsEnabled() {
            return UpdateScheduler.notificationsEnabled(MainActivity.this);
        }

        @JavascriptInterface
        public void setNotificationsEnabled(boolean enabled) {
            UpdateScheduler.setNotificationsEnabled(MainActivity.this, enabled);
            if (enabled) requestNotificationPermission();
        }

        @JavascriptInterface
        public void requestNotificationPermission() {
            if (Build.VERSION.SDK_INT >= 33) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        requestPermissions(new String[]{
                                "android.permission.POST_NOTIFICATIONS"}, 5);
                    }
                });
            }
        }

        /**
         * Download an APK (https, github.com release asset) to cache with
         * progress callbacks, then launch the system installer.
         * JS callbacks: __nopopDownloadProgress(pkg, pct),
         * __nopopDownloadDone(pkg), __nopopDownloadError(pkg, msg)
         */
        @JavascriptInterface
        public void downloadAndInstall(final String pkg, final String url, final String filename) {
            if (!url.startsWith("https://github.com/maximozzilla/")) {
                js("window.__nopopDownloadError && __nopopDownloadError("
                        + JSONObject.quote(pkg) + ",'Blocked download source')");
                return;
            }
            new Thread(new Runnable() {
                @Override public void run() {
                try {
                    File dir = new File(getCacheDir(), "apks");
                    if (!dir.exists()) dir.mkdirs();
                    String safe = filename.replaceAll("[^A-Za-z0-9._-]", "_");
                    File out = new File(dir, safe);
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setRequestProperty("User-Agent", "NoPopStore/1.2");
                    int total = c.getContentLength();
                    try (InputStream in = c.getInputStream();
                         FileOutputStream fos = new FileOutputStream(out)) {
                        byte[] buf = new byte[16384];
                        long done = 0;
                        int n, lastPct = -1;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            done += n;
                            if (total > 0) {
                                int pct = (int) (done * 100 / total);
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    js("window.__nopopDownloadProgress && __nopopDownloadProgress("
                                            + JSONObject.quote(pkg) + "," + pct + ")");
                                }
                            }
                        }
                    }
                    js("window.__nopopDownloadDone && __nopopDownloadDone("
                            + JSONObject.quote(pkg) + ")");
                    Uri uri = Uri.parse("content://com.minhas.nopopstore.apks/" + safe);
                    Intent install = new Intent(Intent.ACTION_VIEW);
                    install.setDataAndType(uri, "application/vnd.android.package-archive");
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(install);
                } catch (Exception e) {
                    js("window.__nopopDownloadError && __nopopDownloadError("
                            + JSONObject.quote(pkg) + ","
                            + JSONObject.quote("Download failed — check connection and retry") + ")");
                }
                }
            }).start();
        }
    }
}

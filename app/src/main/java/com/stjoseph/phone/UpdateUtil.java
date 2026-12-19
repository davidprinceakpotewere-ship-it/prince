package com.stjoseph.phone;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Shared update helpers for the Android app. */
public final class UpdateUtil {
    public static final String REPO = "davidprinceakpotewere-ship-it/prince";
    public static final String INSTALLER_API =
            "https://api.github.com/repos/" + REPO + "/contents/installer_version.json?cb=";
    public static final String WEBSITE_API =
            "https://api.github.com/repos/" + REPO + "/contents/version.json?cb=";
    public static final String CHANNEL_ID = "sj-updates";

    private UpdateUtil() {}

    /** Fetch a GitHub contents-API file and decode its base64 payload. */
    public static JSONObject fetchJson(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url + System.currentTimeMillis()).openConnection();
            c.setRequestProperty("User-Agent", "StJosephAndroid/1.6.0");
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            if (c.getResponseCode() != 200) return null;
            String body = new String(readAll(c.getInputStream()), StandardCharsets.UTF_8);
            JSONObject wrapper = new JSONObject(body);
            String b64 = wrapper.optString("content", "").replaceAll("\\s", "");
            if (b64.isEmpty()) return null;
            byte[] raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            return new JSONObject(new String(raw, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    public static boolean hasInternet() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://api.github.com/").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            return c.getResponseCode() < 500;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Numeric version comparison, ignoring a leading v. */
    public static boolean newer(String remote, String local) {
        try {
            String[] a = remote.replace("v", "").trim().split("\\.");
            String[] b = local.replace("v", "").trim().split("\\.");
            for (int i = 0; i < Math.max(a.length, b.length); i++) {
                int x = i < a.length ? Integer.parseInt(a[i].trim()) : 0;
                int y = i < b.length ? Integer.parseInt(b[i].trim()) : 0;
                if (x != y) return x > y;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static String localVersion(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0.0.0";
        }
    }

    public static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        in.close();
        return out.toByteArray();
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID, "St. Joseph updates", NotificationManager.IMPORTANCE_DEFAULT));
            }
        }
    }

    /** Check the published installer version and notify if newer. */
    public static void checkAndNotify(Context context) {
        createChannel(context);
        if (!hasInternet()) return;
        JSONObject manifest = fetchJson(INSTALLER_API);
        if (manifest == null) return;
        String remote = manifest.optString("version", "");
        if (remote.isEmpty() || !newer(remote, localVersion(context))) return;

        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(context, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("St. Joseph Result Checker - Update available")
                .setContentText("Version " + remote + " is available. Open the app to update.")
                .setContentIntent(pi)
                .setAutoCancel(true);
        NotificationManager nm =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(42, b.build());
    }

    /** Background check every 3 hours, starting one minute from now. */
    public static void scheduleBackgroundCheck(Context context) {
        createChannel(context);
        Intent i = new Intent(context, UpdateCheckerReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(context, 7, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 60 * 1000, 3 * 60 * 60 * 1000, pi);
    }
}

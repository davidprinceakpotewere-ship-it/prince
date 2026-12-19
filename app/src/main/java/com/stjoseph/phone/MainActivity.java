package com.stjoseph.phone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MainActivity extends Activity {
    static { System.loadLibrary("native-lib"); System.loadLibrary("node"); }
    public native int startNodeWithArguments(String[] arguments);

    private static class CheckResult {
        boolean online;
        String error = "";
        String appVersion = "";
        String siteVersion = "";
        String apkUrl = "";
        String siteUrl = "";
    }

    private WebView web;
    private TextView tvGateTitle, tvGateDetail, tvLocal, tvOnline, tvStatus;
    private Button btnRetry, btnOffline, btnUpdate, btnRun, btnKeys, btnSiteUpdate, btnFolder;
    private View gatePanel, mainPanel;
    private File projectDir;
    private boolean nodeStarted = false;
    private boolean offlineMode = false;
    private String pendingSiteUrl = "";
    private File apkFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        web = findViewById(R.id.web);
        tvGateTitle = findViewById(R.id.tvGateTitle);
        tvGateDetail = findViewById(R.id.tvGateDetail);
        tvLocal = findViewById(R.id.tvLocal);
        tvOnline = findViewById(R.id.tvOnline);
        tvStatus = findViewById(R.id.tvStatus);
        btnRetry = findViewById(R.id.btnRetry);
        btnOffline = findViewById(R.id.btnOffline);
        btnUpdate = findViewById(R.id.btnUpdate);
        btnRun = findViewById(R.id.btnRun);
        btnKeys = findViewById(R.id.btnKeys);
        btnSiteUpdate = findViewById(R.id.btnSiteUpdate);
        btnFolder = findViewById(R.id.btnFolder);
        gatePanel = findViewById(R.id.gatePanel);
        mainPanel = findViewById(R.id.mainPanel);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        web.setWebViewClient(new WebViewClient());

        projectDir = new File(getFilesDir(), "nodejs-project");
        copyAssetsIfNeeded();

        btnRun.setOnClickListener(v -> {
            startNode();
            tvStatus.setText("Starting the website... tap again in a few seconds if it is not ready.");
            web.postDelayed(() -> web.loadUrl("http://127.0.0.1:5000/"), 3500);
        });
        btnKeys.setOnClickListener(v -> showKeys());
        btnFolder.setOnClickListener(v -> showFileExplorer(projectDir));
        btnRetry.setOnClickListener(v -> runStartupCheck());
        btnOffline.setOnClickListener(v -> enterApp(true));
        btnUpdate.setOnClickListener(v -> installApk());
        btnSiteUpdate.setOnClickListener(v -> {
            if (!pendingSiteUrl.isEmpty()) new DownloadSite(pendingSiteUrl, tvSiteVersion()).execute();
        });

        if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 44);
        }
        UpdateUtil.scheduleBackgroundCheck(this);
        runStartupCheck();
    }

    private void runStartupCheck() {
        gatePanel.setVisibility(View.VISIBLE);
        mainPanel.setVisibility(View.GONE);
        btnRetry.setVisibility(View.GONE);
        btnOffline.setVisibility(View.GONE);
        btnUpdate.setVisibility(View.GONE);
        tvGateTitle.setText("St. Joseph Result Checker");
        tvGateDetail.setText("Checking internet connection, then for updates. This uses almost no data.");
        tvLocal.setText("");
        tvOnline.setText("");
        new StartupCheck().execute();
    }

    private class StartupCheck extends AsyncTask<Void, Void, CheckResult> {
        @Override protected CheckResult doInBackground(Void... v) {
            CheckResult r = new CheckResult();
            try {
                if (!UpdateUtil.hasInternet()) { r.error = "No internet connection."; return r; }
                r.online = true;
                JSONObject app = UpdateUtil.fetchJson(UpdateUtil.INSTALLER_API);
                if (app == null) { r.error = "Could not reach the update page."; return r; }
                r.appVersion = app.optString("version", "");
                JSONObject and = app.optJSONObject("android");
                if (and != null) r.apkUrl = and.optString("apk_url", "");

                JSONObject site = UpdateUtil.fetchJson(UpdateUtil.WEBSITE_API);
                if (site != null) {
                    r.siteVersion = site.optString("version", "");
                    r.siteUrl = site.optString("download_url", "");
                }
            } catch (Exception e) {
                r.error = e.getMessage() == null ? "Update check failed." : e.getMessage();
            }
            return r;
        }

        @Override protected void onPostExecute(CheckResult r) {
            String local = UpdateUtil.localVersion(MainActivity.this);
            if (!r.online || !r.error.isEmpty()) {
                tvGateTitle.setText("Internet connection required");
                tvGateDetail.setText("No internet connection was found. You can retry, or continue offline. "
                        + "In offline mode only the local website can be started - updates are disabled.");
                tvLocal.setText("On this computer: v" + local);
                tvOnline.setText("On the website: not checked");
                btnRetry.setVisibility(View.VISIBLE);
                btnOffline.setVisibility(View.VISIBLE);
                return;
            }
            tvLocal.setText("On this computer: v" + local);
            tvOnline.setText("On the website: v" + (r.appVersion.isEmpty() ? "?" : r.appVersion));
            if (!r.appVersion.isEmpty() && UpdateUtil.newer(r.appVersion, local)) {
                tvGateTitle.setText("Update required");
                tvGateDetail.setText("A newer build is published. You must update before you can continue.");
                btnUpdate.setText("Install update v" + r.appVersion);
                btnUpdate.setVisibility(View.VISIBLE);
                if (!r.apkUrl.isEmpty()) new DownloadApk(r.apkUrl).execute();
                return;
            }
            if (!r.appVersion.isEmpty() && UpdateUtil.newer(local, r.appVersion)) {
                tvGateDetail.setText("The online build is older than the installed one. "
                        + "The installed build will be kept.");
                web.postDelayed(() -> enterApp(false), 1200);
                return;
            }
            String siteLocal = readLocalSiteVersion();
            if (!r.siteVersion.isEmpty() && UpdateUtil.newer(r.siteVersion, siteLocal)) {
                pendingSiteUrl = r.siteUrl;
                tvGateDetail.setText("Website update v" + r.siteVersion + " is available. "
                        + "You can update it from the dashboard; the app itself is current.");
                web.postDelayed(() -> {
                    enterApp(false);
                    if (!pendingSiteUrl.isEmpty()) btnSiteUpdate.setVisibility(View.VISIBLE);
                }, 900);
                return;
            }
            if (!r.siteVersion.isEmpty() && UpdateUtil.newer(siteLocal, r.siteVersion)) {
                tvGateDetail.setText("The published website is older than the installed one. "
                        + "The installed website will be kept.");
            } else {
                tvGateDetail.setText("Everything is up to date.");
            }
            web.postDelayed(() -> enterApp(false), 900);
        }
    }

    private void enterApp(boolean offline) {
        offlineMode = offline;
        gatePanel.setVisibility(View.GONE);
        mainPanel.setVisibility(View.VISIBLE);
        btnUpdate.setVisibility(offline ? View.GONE : btnUpdate.getVisibility());
        btnSiteUpdate.setVisibility(offline ? View.GONE : btnSiteUpdate.getVisibility());
        btnRun.setEnabled(true);
        btnKeys.setEnabled(true);
        tvStatus.setText(offline
                ? "Offline mode - only the local website can be started. Updates are unavailable."
                : "Ready. Tap START WEBSITE to run the local site.");
    }

    private String tvSiteVersion() { return "v" + readLocalSiteVersion(); }

    private void copyAssetsIfNeeded() {
        File marker = new File(projectDir, "server.js");
        if (marker.exists()) return;
        projectDir.mkdirs();
        try { copyAssetFolder("", projectDir); }
        catch (Exception e) { tvStatus.setText("Could not prepare website files: " + e.getMessage()); }
    }

    private void copyAssetFolder(String path, File dest) throws Exception {
        String[] items = getAssets().list(path);
        if (items == null) {
            if (!dest.exists()) {
                try (InputStream in = getAssets().open(path);
                     FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] b = new byte[8192]; int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
            }
            return;
        }
        dest.mkdirs();
        for (String item : items) {
            String child = path.isEmpty() ? item : path + "/" + item;
            copyAssetFolder(child, new File(dest, item));
        }
    }

    private void startNode() {
        if (nodeStarted) return;
        nodeStarted = true;
        new Thread(() -> {
            try {
                startNodeWithArguments(new String[]{
                        "node", new File(projectDir, "server.js").getAbsolutePath()});
            } catch (Throwable t) {
                runOnUiThread(() -> tvStatus.setText("Server error: " + t.getMessage()));
            }
        }, "sj-node").start();
    }

    /** In-app file browser for the downloaded website folder (Windows-style). */
    private void showFileExplorer(final File dir) {
        File[] kids = dir.listFiles();
        java.util.List<String> names = new java.util.ArrayList<>();
        if (dir.getParentFile() != null) names.add("..");
        if (kids != null) {
            java.util.Arrays.sort(kids, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : kids) names.add(f.isDirectory() ? f.getName() + "/" : f.getName());
        }
        final String[] items = names.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Website folder: " + dir.getAbsolutePath())
                .setItems(items, (dialog, which) -> {
                    String picked = items[which];
                    if (picked.equals("..")) {
                        showFileExplorer(dir.getParentFile());
                    } else {
                        File f = new File(dir, picked.endsWith("/")
                                ? picked.substring(0, picked.length() - 1) : picked);
                        if (f.isDirectory()) showFileExplorer(f);
                        else showTextFile(f);
                    }
                })
                .setPositiveButton("Close", null)
                .show();
    }

    private void showTextFile(File f) {
        try {
            byte[] all = UpdateUtil.readAll(new java.io.FileInputStream(f));
            int max = Math.min(all.length, 200 * 1024);
            String text = new String(all, 0, max, StandardCharsets.UTF_8);
            if (all.length > max) text += "\n\n... (file truncated) ...";
            ScrollView sv = new ScrollView(this);
            TextView tv = new TextView(this);
            tv.setTextColor(0xFF111827);
            tv.setTextSize(12);
            tv.setText(text);
            sv.addView(tv);
            new AlertDialog.Builder(this).setTitle(f.getName()).setView(sv)
                    .setPositiveButton("Close", null).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not open file: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Android equivalent of the Windows "Show All Login Keys" window. */
    private void showKeys() {
        StringBuilder sb = new StringBuilder();
        String[] names = {"admin-key.txt", "test-key.txt", "teacher-keys.txt"};
        for (String name : names) {
            sb.append("=== ").append(name).append(" ===\n");
            try {
                File f = new File(projectDir, "data/" + name);
                if (f.exists()) {
                    sb.append(new String(UpdateUtil.readAll(new java.io.FileInputStream(f)),
                            StandardCharsets.UTF_8)).append("\n");
                } else {
                    sb.append("(not found)\n");
                }
            } catch (Exception e) {
                sb.append("(unreadable)\n");
            }
        }
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setTextColor(0xFF111827);
        tv.setTextSize(13);
        tv.setText(sb.toString());
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("All login keys")
                .setView(sv)
                .setPositiveButton("Close", null)
                .show();
    }

    private String readLocalSiteVersion() {
        try {
            File f = new File(projectDir, "install_version.json");
            if (f.exists()) {
                JSONObject o = new JSONObject(new String(UpdateUtil.readAll(
                        new java.io.FileInputStream(f)), StandardCharsets.UTF_8));
                return o.optString("version", UpdateUtil.localVersion(this));
            }
        } catch (Exception ignored) {}
        return UpdateUtil.localVersion(this);
    }

    private File downloadTo(String url, String name) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "StJosephAndroid/1.6.0");
        c.setConnectTimeout(30000);
        c.setReadTimeout(60000);
        File out = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name);
        try (InputStream in = c.getInputStream(); FileOutputStream f = new FileOutputStream(out)) {
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) f.write(b, 0, n);
        }
        c.disconnect();
        return out;
    }

    private class DownloadApk extends AsyncTask<String, Void, String> {
        private final String url;
        DownloadApk(String url) { this.url = url; }
        @Override protected String doInBackground(String... v) {
            if (url == null || url.isEmpty()) return "No APK URL";
            try { apkFile = downloadTo(url, "StJosephResultChecker.apk"); return "ok"; }
            catch (Exception e) { return e.getMessage(); }
        }
        @Override protected void onPostExecute(String r) {
            if (r.equals("ok")) {
                btnUpdate.setEnabled(true);
                tvGateDetail.setText("Update downloaded. Tap Install update to finish.");
            }
        }
    }

    private class DownloadSite extends AsyncTask<String, Void, String> {
        private final String url;
        private final String version;
        DownloadSite(String url, String version) { this.url = url; this.version = version; }
        @Override protected String doInBackground(String... v) {
            if (url == null || url.isEmpty()) return "No download URL";
            try {
                File zip = downloadTo(url, "site-update.zip");
                File tmp = new File(getFilesDir(), "site-update-tmp");
                if (tmp.exists()) deleteRecursive(tmp);
                tmp.mkdirs();
                try (ZipInputStream zis = new ZipInputStream(new java.io.FileInputStream(zip))) {
                    ZipEntry e;
                    while ((e = zis.getNextEntry()) != null) {
                        if (e.isDirectory()) continue;
                        File f = new File(tmp, e.getName());
                        f.getParentFile().mkdirs();
                        try (FileOutputStream out = new FileOutputStream(f)) {
                            byte[] b = new byte[8192]; int n;
                            while ((n = zis.read(b)) > 0) out.write(b, 0, n);
                        }
                    }
                }
                File[] kids = tmp.listFiles();
                File src = tmp;
                if (kids != null && kids.length == 1 && kids[0].isDirectory()) src = kids[0];
                // Preserve local student data, as the Windows version does.
                File data = new File(projectDir, "data");
                File saved = new File(getFilesDir(), "sj-data-backup");
                if (data.exists()) {
                    if (saved.exists()) deleteRecursive(saved);
                    copyFolder(data, saved);
                }
                deleteRecursive(projectDir);
                projectDir.mkdirs();
                copyFolder(src, projectDir);
                if (saved.exists()) {
                    copyFolder(saved, new File(projectDir, "data"));
                    deleteRecursive(saved);
                }
                JSONObject meta = new JSONObject();
                meta.put("version", version.replace("v", ""));
                try (FileOutputStream f = new FileOutputStream(new File(projectDir, "install_version.json"))) {
                    f.write(meta.toString().getBytes(StandardCharsets.UTF_8));
                }
                return "ok";
            } catch (Exception e) { return e.getMessage(); }
        }
        @Override protected void onPostExecute(String r) {
            btnSiteUpdate.setVisibility(View.GONE);
            tvStatus.setText(r.equals("ok")
                    ? "Website updated. Tap START WEBSITE."
                    : "Website update failed: " + r);
        }
    }

    private void copyFolder(File src, File dst) throws Exception {
        File[] kids = src.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            File d = new File(dst, f.getName());
            if (f.isDirectory()) { d.mkdirs(); copyFolder(f, d); }
            else {
                try (InputStream in = new java.io.FileInputStream(f);
                     FileOutputStream out = new FileOutputStream(d)) {
                    byte[] b = new byte[8192]; int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
            }
        }
    }

    private void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    private void installApk() {
        if (apkFile == null || !apkFile.exists()) {
            Toast.makeText(this, "Update is still downloading. Try again shortly.", Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    @Override public void onBackPressed() {
        if (mainPanel.getVisibility() == View.VISIBLE && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}

package com.zama.common;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * One update mechanism, shared by every app.
 *
 * Site side: /app/version.json next to the APK, generated from the APK itself at publish time.
 * App side: Updater.attach(...) adds a bar when the site's versionCode is higher than ours.
 * The download is verified against the published sha256, then handed to Android's installer.
 * Android always asks for one Install tap - nothing here claims otherwise.
 */
public class Updater {

    public static final String AUTHORITY_SUFFIX = ".updates";
    static final long SIX_HOURS = 6L * 60L * 60L * 1000L;

    public interface OnResult {
        void onResult(String message);
    }

    // ------------------------------------------------------------------ public

    /**
     * Checks the site (at most once every six hours) and adds an update bar to host when there is one.
     */
    public static void attach(final Activity act, final LinearLayout host,
                              final String versionUrl, final int currentVersionCode,
                              final int accent, final int textColor) {
        if (act == null || host == null || versionUrl == null) return;
        SharedPreferences sp = act.getSharedPreferences("updater", Context.MODE_PRIVATE);
        long last = sp.getLong("lastCheck", 0L);
        boolean due = System.currentTimeMillis() - last > SIX_HOURS;
        if (!due) {
            String cached = sp.getString("pendingJson", "");
            if (cached != null && cached.length() > 0) {
                try { showBarIfNewer(act, host, new JSONObject(cached), currentVersionCode, accent, textColor); }
                catch (Exception ignored) {}
            }
            return;
        }
        checkNow(act, host, versionUrl, currentVersionCode, accent, textColor, false, null);
    }

    /** Manual check, from an About screen. Always reports back through cb. */
    public static void checkManually(final Activity act, final LinearLayout host,
                                     final String versionUrl, final int currentVersionCode,
                                     final int accent, final int textColor, final OnResult cb) {
        checkNow(act, host, versionUrl, currentVersionCode, accent, textColor, true, cb);
    }

    // ------------------------------------------------------------------ check

    static void checkNow(final Activity act, final LinearLayout host, final String versionUrl,
                         final int currentVersionCode, final int accent, final int textColor,
                         final boolean manual, final OnResult cb) {
        new Thread(new Runnable() {
            public void run() {
                String body = null;
                String problem = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(versionUrl).openConnection();
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("accept", "application/json");
                    if (c.getResponseCode() == 200) {
                        InputStream in = c.getInputStream();
                        byte[] buf = new byte[8192];
                        StringBuilder sb = new StringBuilder();
                        int n;
                        while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
                        in.close();
                        body = sb.toString();
                    } else {
                        problem = "site ne jawab nahi diya";
                    }
                } catch (Exception e) {
                    problem = "internet nahi mila";
                }
                final String b = body;
                final String pr = problem;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        Context ctx = act;
                        SharedPreferences sp = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE);
                        sp.edit().putLong("lastCheck", System.currentTimeMillis()).apply();
                        if (b == null) {
                            if (manual && cb != null) cb.onResult("Update check nahi hua - " + pr + ".");
                            return;
                        }
                        JSONObject o;
                        try { o = new JSONObject(b); } catch (Exception e) {
                            if (manual && cb != null) cb.onResult("Site ne naya format bheja.");
                            return;
                        }
                        sp.edit().putString("pendingJson", b).apply();
                        boolean shown = showBarIfNewer(act, host, o, currentVersionCode, accent, textColor);
                        if (manual && cb != null) {
                            cb.onResult(shown ? "Naya version maujood hai - upar dekho." : "Sab latest hai.");
                        }
                    }
                });
            }
        }).start();
    }

    static boolean showBarIfNewer(final Activity act, LinearLayout host, JSONObject o,
                                  final int currentVersionCode, int accent, int textColor) {
        // Rule 1: never offer a build that belongs to a different app.
        // Two package ids install side by side and can never update each other,
        // so a mismatch here means the site is serving the wrong file.
        final String sitePackage = o.optString("package", "");
        if (sitePackage.length() == 0 || !sitePackage.equals(act.getPackageName())) return false;

        // Rule 2: compare versionCode, never versionName. A version name can be
        // anything; only the integer decides whether Android will install over us.
        final int remote = o.optInt("versionCode", 0);
        if (remote <= currentVersionCode) return false;
        final String versionName = o.optString("versionName", "");
        final long size = o.optLong("sizeBytes", 0);
        final String apkUrl = o.optString("apkUrl", "");
        final String sha = o.optString("sha256", "");
        if (apkUrl.length() == 0) return false;

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF2A2313);
        g.setCornerRadius(20);
        g.setStroke(2, 0xFF5A4A1E);
        bar.setBackground(g);
        bar.setPadding(28, 18, 28, 18);

        TextView t = new TextView(act);
        t.setText("Naya version " + versionName + (size > 0 ? " - " + mb(size) : "") + " - Install karo");
        t.setTextSize(13);
        t.setTextColor(0xFFFBBF24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView status = new TextView(act);
        status.setTextColor(textColor);
        status.setTextSize(12);
        status.setPadding(16, 0, 0, 0);
        bar.addView(status);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 18);
        host.addView(bar, lp);

        bar.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                status.setText("download...");
                download(act, apkUrl, sha, status, versionName);
            }
        });
        return true;
    }

    // ------------------------------------------------------- headless (engine) API

    /**
     * Callback for hosts that have no Android view hierarchy of their own, such as a Godot
     * plugin. Every method is called on a background thread.
     */
    public interface Listener {
        void onAvailable(int versionCode, String versionName, long sizeBytes, String apkUrl, String sha256);
        void onUpToDate(int currentVersionCode);
        void onReady(String path);
        void onFailed(String reason);
    }

    /** The versionCode Android has on record for this app. */
    public static int installedVersionCode(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Same check as the bar, without any UI. Same two rules: the site's package must equal ours,
     * and only a greater versionCode counts as an update.
     */
    public static void checkHeadless(final Context ctx, final String versionUrl,
                                     final int currentVersionCode, final Listener l) {
        if (ctx == null || versionUrl == null || l == null) return;
        new Thread(new Runnable() {
            public void run() {
                JSONObject o = null;
                String problem = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(versionUrl).openConnection();
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("accept", "application/json");
                    if (c.getResponseCode() == 200) {
                        InputStream in = c.getInputStream();
                        byte[] buf = new byte[8192];
                        StringBuilder sb = new StringBuilder();
                        int n;
                        while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
                        in.close();
                        o = new JSONObject(sb.toString());
                    } else {
                        problem = "site ne jawab nahi diya";
                    }
                } catch (Exception e) {
                    problem = "internet nahi mila";
                }
                if (o == null) { l.onFailed(problem == null ? "version.json padha nahi gaya" : problem); return; }

                final String sitePackage = o.optString("package", "");
                if (sitePackage.length() == 0 || !sitePackage.equals(ctx.getPackageName())) {
                    l.onFailed("site ka build dusre app ka hai");
                    return;
                }
                final int remote = o.optInt("versionCode", 0);
                if (remote <= currentVersionCode) { l.onUpToDate(currentVersionCode); return; }
                l.onAvailable(remote, o.optString("versionName", ""), o.optLong("sizeBytes", 0),
                        o.optString("apkUrl", ""), o.optString("sha256", ""));
            }
        }).start();
    }

    /**
     * Downloads an update and verifies its sha256, then reports the file path instead of opening
     * the installer. The host decides what to do with the file; Android still needs one user tap
     * before anything installs.
     */
    public static void downloadHeadless(final Context ctx, final String apkUrl, final String sha,
                                        final Listener l) {
        if (ctx == null || apkUrl == null || l == null) return;
        new Thread(new Runnable() {
            public void run() {
                File out = new File(ctx.getCacheDir(), "update.apk");
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(apkUrl).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(60000);
                    if (c.getResponseCode() != 200) { l.onFailed("download nahi hua"); return; }
                    InputStream in = c.getInputStream();
                    OutputStream os = new FileOutputStream(out);
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    os.flush(); os.close(); in.close();
                    if (sha != null && sha.length() > 0) {
                        String got = sha256(out);
                        if (!got.equalsIgnoreCase(sha)) {
                            out.delete();
                            l.onFailed("file ka hash match nahi hua");
                            return;
                        }
                    }
                    l.onReady(out.getAbsolutePath());
                } catch (Exception e) {
                    l.onFailed("download nahi hua");
                }
            }
        }).start();
    }

    static String mb(long bytes) {
        if (bytes <= 0) return "";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1) return String.format("%.1f MB", mb);
        return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
    }

    // ------------------------------------------------------------------ download + install

    static void download(final Activity act, final String apkUrl, final String sha,
                         final TextView status, final String versionName) {
        new Thread(new Runnable() {
            public void run() {
                File out = new File(act.getCacheDir(), "update.apk");
                String problem = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(apkUrl).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(60000);
                    c.setInstanceFollowRedirects(true);
                    if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                    InputStream in = c.getInputStream();
                    OutputStream os = new FileOutputStream(out);
                    byte[] buf = new byte[65536];
                    long total = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) { os.write(buf, 0, n); total += n; }
                    os.close(); in.close();
                    if (sha != null && sha.length() > 0) {
                        String got = sha256(out);
                        if (!got.equalsIgnoreCase(sha)) throw new Exception("sha mismatch");
                    }
                } catch (Exception e) {
                    problem = e.getMessage() == null ? "download fail" : e.getMessage();
                }
                final String pr = problem;
                final File f = out;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        if (pr != null) {
                            status.setText("kharab, dobara");
                            if (f.exists()) f.delete();
                            return;
                        }
                        status.setText("install tap karo");
                        install(act, f);
                    }
                });
            }
        }).start();
    }

    static void install(Activity act, File apk) {
        try {
            Uri uri = Uri.parse("content://" + act.getPackageName() + AUTHORITY_SUFFIX + "/" + apk.getName());
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            // Nothing else we can do without the system installer.
        }
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new java.io.FileInputStream(f);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // ------------------------------------------------------------------ provider

    /**
     * Serves the downloaded APK to the system installer without any dependency.
     * Manifest entry per app:
     *   <provider android:name="com.zama.common.UpdateFileProvider"
     *       android:authorities="<package>.updates" android:exported="false"
     *       android:grantUriPermissions="true" />
     */
    public static class UpdateFileProvider extends ContentProvider {
        public boolean onCreate() { return true; }

        public ParcelFileDescriptor openFile(Uri uri, String mode) {
            try {
                File f = new File(getContext().getCacheDir(), uri.getLastPathSegment());
                return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            } catch (Exception e) {
                return null;
            }
        }

        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            File f = new File(getContext().getCacheDir(), uri.getLastPathSegment());
            String[] cols = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor c = new MatrixCursor(cols, 1);
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        }

        public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
        public Uri insert(Uri uri, ContentValues values) { return null; }
        public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
    }
}

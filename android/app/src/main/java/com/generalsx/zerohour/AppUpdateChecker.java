package com.generalsx.zerohour;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Mohammad Alwadi 17/12/2026 Tells players of the Alwadi Edition when a newer edition is out.
 *
 * The update system of the original port (UpdateManager) follows the original project and its
 * engine downloads are off in this edition, so it never hears of a new Alwadi Edition release.
 * This checks the edition's own GitHub releases instead: at most once a day, when the launcher
 * opens and "check for updates automatically" is on, it asks for
 * github.com/MohammadAlwadi/GeneralsZH-Android-Port/releases/latest without following the
 * redirect; the redirect names the newest release's tag (v1.4.3.2-alwadi). If that version is
 * higher than the installed one, the launcher offers to open the release page, where the player
 * downloads the APK and installs it over this one -- Android installs an app from outside the
 * Play Store only with the player's tap, so there is no silent update.
 *
 * The redirect is used rather than api.github.com, which answers only 60 requests an hour per
 * address -- a mobile operator puts many phones behind one address.
 */
final class AppUpdateChecker {

    private static final String TAG = "GXAlwadiUpdate";

    static final String RELEASES_PAGE =
        "https://github.com/MohammadAlwadi/GeneralsZH-Android-Port/releases/latest";

    private static final String PREFS = "gx_alwadi_update";
    private static final String KEY_LAST_CHECK = "last_check";
    private static final String KEY_SKIPPED = "skipped_version";
    private static final long CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;

    interface Listener {
        /** On the main thread: newer is a version like "1.4.3.3-alwadi". */
        void onNewerVersion(String newer);
    }

    private AppUpdateChecker() {}

    /**
     * Checks in the background (once a day unless force) and calls listener on the main thread
     * only when a newer version is out that the player has not chosen to skip.
     */
    static void checkInBackground(final Activity activity, final boolean force, final Listener listener) {
        final Context app = activity.getApplicationContext();
        final SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long last = prefs.getLong(KEY_LAST_CHECK, 0);
        if (!force && now - last >= 0 && now - last < CHECK_INTERVAL_MS) {
            return;
        }
        final String installed = installedVersion(app);
        new Thread(() -> {
            String latest = latestReleaseVersion();
            if (latest == null) {
                return;     // offline or GitHub unreachable: try again next time
            }
            prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply();
            if (compareVersions(latest, installed) <= 0) {
                return;
            }
            if (!force && latest.equals(prefs.getString(KEY_SKIPPED, ""))) {
                return;
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    listener.onNewerVersion(latest);
                }
            });
        }, "AlwadiUpdateCheck").start();
    }

    /** "Skip this version": no more reminders about it; a later one is offered again. */
    static void skipVersion(Context context, String version) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SKIPPED, version).apply();
    }

    static void openReleasePage(Activity activity) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE)));
        } catch (Exception e) {
            Log.w(TAG, "no browser for " + RELEASES_PAGE, e);
        }
    }

    static String installedVersion(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            return name == null ? "" : name;
        } catch (Exception e) {
            return "";
        }
    }

    /** The newest release's version ("1.4.3.2-alwadi", without the "v"), or null. */
    private static String latestReleaseVersion() {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(RELEASES_PAGE).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", "GeneralsZH-Alwadi-Edition");
            int code = conn.getResponseCode();
            String location = conn.getHeaderField("Location");
            if (code / 100 != 3 || location == null) {
                Log.i(TAG, "no release redirect (HTTP " + code + ")");
                return null;
            }
            int tagAt = location.lastIndexOf("/tag/");
            if (tagAt < 0) {
                return null;    // no release published yet
            }
            String tag = Uri.decode(location.substring(tagAt + 5));
            if (tag.startsWith("v") || tag.startsWith("V")) {
                tag = tag.substring(1);
            }
            return tag.isEmpty() ? null : tag;
        } catch (Exception e) {
            Log.i(TAG, "update check failed: " + e);
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Compares the numbers of two versions ("1.4.3.2-alwadi" against "1.4.3.10-alwadi"),
     * ignoring any text after them; missing parts count as 0.
     */
    static int compareVersions(String a, String b) {
        int[] x = numbers(a);
        int[] y = numbers(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0;
            int q = i < y.length ? y[i] : 0;
            if (p != q) {
                return p < q ? -1 : 1;
            }
        }
        return 0;
    }

    private static int[] numbers(String version) {
        String core = version == null ? "" : version.trim();
        int end = 0;
        while (end < core.length() && (Character.isDigit(core.charAt(end)) || core.charAt(end) == '.')) {
            end++;
        }
        core = core.substring(0, end);
        if (core.isEmpty()) {
            return new int[0];
        }
        String[] parts = core.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = parts[i].isEmpty() ? 0 : Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }
}

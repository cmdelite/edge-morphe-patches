package app.edge.extension.webapk;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Builds and installs a local WebAPK through PackageInstaller. */
public final class WebApkInstaller {
    private static final String TAG = WebApkPackageValidator.TAG;
    private static final String ACTION_RESULT = "app.edge.extension.webapk.INSTALL_RESULT";
    private static final AtomicInteger NEXT_REQUEST_CODE = new AtomicInteger(1);
    private static final String PENDING_PREFS = "webapk_local_install";
    private static final String KEY_PENDING_PACKAGE = "pending_package";
    private static final String KEY_PENDING_TIME = "pending_time";
    private static final long PENDING_MAX_AGE_MS = 24L * 60L * 60L * 1000L;
    private static final long RESULT_TIMEOUT_MS = 15L * 60L * 1000L;
    // Deduplicates rapid taps for the same page/manifest while a build is in flight;
    // entries are removed in finally so failed attempts can be retried.
    private static final Set<String> IN_FLIGHT = new HashSet<>();

    private WebApkInstaller() {}

    public static void installFromUrl(final Context context, final String url, final String title) {
        installFromUrl(context, url, title, null);
    }

    public static void installFromUrl(final Context context, final String url, final String title,
            final String manifestUrl) {
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final String key = inFlightKey(url, manifestUrl);
        synchronized (IN_FLIGHT) {
            if (!IN_FLIGHT.add(key)) {
                Log.i(TAG, "Local WebAPK install already in progress for " + url);
                return;
            }
        }
        try {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        WebApkSiteInfo info = WebApkFetcher.fetch(url, title, manifestUrl);
                        byte[] apk = WebApkBuilder.buildApk(app, info);
                        String packageName = WebApkBuilder.packageNameFor(app, info);
                        installApk(app, packageName, apk);
                    } catch (Throwable t) {
                        Log.e(TAG, "Local WebAPK build failed", t);
                        toast(app, "Could not create WebAPK: " + t.getMessage());
                    } finally {
                        synchronized (IN_FLIGHT) {
                            IN_FLIGHT.remove(key);
                        }
                    }
                }
            }, "EdgeWebApkBuild");
            thread.start();
        } catch (RuntimeException | Error e) {
            synchronized (IN_FLIGHT) {
                IN_FLIGHT.remove(key);
            }
            throw e;
        }
    }

    private static String inFlightKey(String url, String manifestUrl) {
        String canonical = WebApkPackageValidator.canonicalizeUrl(url);
        if (canonical == null) canonical = url == null ? "" : url;
        String override = "";
        if (manifestUrl != null && !manifestUrl.trim().isEmpty()) {
            String resolved = WebApkPackageValidator.resolveUrl(canonical, manifestUrl);
            override = resolved != null ? resolved : manifestUrl.trim();
        }
        return canonical + "\n" + override;
    }

    private static void toast(final Context context, final String message) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void unregisterQuietly(Context context, BroadcastReceiver receiver) {
        try {
            context.unregisterReceiver(receiver);
        } catch (Throwable ignored) {
        }
    }

    /** Package-visible so standalone on-device test harnesses can reuse the exact install path. */
    static void installApk(final Context context, final String packageName, final byte[] apk) {
        if (context == null || packageName == null || apk == null) {
            Log.e(TAG, "PackageInstaller called with missing arguments");
            return;
        }
        PackageInstaller installer = null;
        int sessionId = -1;
        PackageInstaller.Session session = null;
        BroadcastReceiver receiver = null;
        boolean registered = false;
        boolean committed = false;
        try {
            installer = context.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setSize(apk.length);
            sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            try (OutputStream out = session.openWrite("base.apk", 0, apk.length)) {
                out.write(apk);
                session.fsync(out);
            }

            final Context appCtx = context.getApplicationContext() != null
                    ? context.getApplicationContext() : context;
            // Unique per-install action so a stale receiver/callback or a spoofed broadcast from
            // another app cannot complete this install. On API < 33 dynamic receivers cannot be
            // marked NOT_EXPORTED, so the unguessable action is the main guard there.
            final String action = ACTION_RESULT + "." + UUID.randomUUID();
            final Handler timeoutHandler = new Handler(Looper.getMainLooper());
            final BroadcastReceiver resultReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) {
                        timeoutHandler.removeCallbacksAndMessages(null);
                        unregisterQuietly(ctx, this);
                        clearPending(appCtx, packageName);
                        toast(appCtx, "WebAPK install failed: empty result");
                        return;
                    }
                    int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                            PackageInstaller.STATUS_FAILURE);
                    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                        if (confirm == null) {
                            timeoutHandler.removeCallbacksAndMessages(null);
                            unregisterQuietly(ctx, this);
                            clearPending(appCtx, packageName);
                            Log.e(TAG, "Install confirmation intent missing");
                            toast(appCtx, "WebAPK install confirmation unavailable");
                            return;
                        }
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            ctx.startActivity(confirm);
                        } catch (Throwable t) {
                            timeoutHandler.removeCallbacksAndMessages(null);
                            Log.e(TAG, "Unable to show install confirmation", t);
                            unregisterQuietly(ctx, this);
                            clearPending(appCtx, packageName);
                            toast(appCtx, "WebAPK install confirmation failed");
                        }
                        return;
                    }
                    timeoutHandler.removeCallbacksAndMessages(null);
                    unregisterQuietly(ctx, this);
                    String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    if (status == PackageInstaller.STATUS_SUCCESS) {
                        Log.i(TAG, "Installed local WebAPK " + packageName);
                        WebApkRegistry.updateAfterInstall(ctx, packageName);
                        clearPending(appCtx, packageName);
                        toast(ctx, "WebAPK installed");
                    } else {
                        Log.w(TAG, "Install failed status=" + status + " msg=" + msg);
                        clearPending(appCtx, packageName);
                        toast(ctx, "WebAPK install failed: " + (msg == null ? status : msg));
                    }
                }
            };
            receiver = resultReceiver;
            IntentFilter filter = new IntentFilter(action);
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(resultReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                context.registerReceiver(resultReceiver, filter);
            }
            registered = true;
            Intent callback = new Intent(action).setPackage(context.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pending = PendingIntent.getBroadcast(context,
                    NEXT_REQUEST_CODE.getAndIncrement(), callback, flags);
            markPending(appCtx, packageName);
            session.commit(pending.getIntentSender());
            committed = true;
            timeoutHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    unregisterQuietly(appCtx, resultReceiver);
                    Log.w(TAG, "Timed out waiting for install result for " + packageName);
                }
            }, RESULT_TIMEOUT_MS);
        } catch (Throwable t) {
            Log.e(TAG, "PackageInstaller session failed", t);
            toast(context, "WebAPK install failed: " + t.getMessage());
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
            }
            if (!committed) {
                clearPending(context, packageName);
                if (sessionId != -1 && installer != null) {
                    try {
                        installer.abandonSession(sessionId);
                    } catch (Throwable ignored) {
                    }
                }
                if (registered && receiver != null) {
                    unregisterQuietly(context, receiver);
                }
            }
        }
    }

    private static SharedPreferences pendingPrefs(Context context) {
        return context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE);
    }

    private static void markPending(Context context, String packageName) {
        try {
            pendingPrefs(context).edit()
                    .putString(KEY_PENDING_PACKAGE, packageName)
                    .putLong(KEY_PENDING_TIME, System.currentTimeMillis())
                    .commit();
        } catch (Throwable t) {
            Log.w(TAG, "Unable to persist pending WebAPK install", t);
        }
    }

    private static void clearPending(Context context, String packageName) {
        try {
            if (context == null) return;
            SharedPreferences prefs = pendingPrefs(context);
            String pending = prefs.getString(KEY_PENDING_PACKAGE, null);
            if (pending == null || packageName == null || packageName.equals(pending)) {
                prefs.edit()
                        .remove(KEY_PENDING_PACKAGE)
                        .remove(KEY_PENDING_TIME)
                        .commit();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Completes a local WebAPK registration if Edge died between submitting a PackageInstaller
     * session and receiving its result broadcast. Runs on the main thread from registry sync.
     */
    static void reconcilePendingInstall(Context context) {
        if (context == null) return;
        try {
            Context app = context.getApplicationContext() != null
                    ? context.getApplicationContext() : context;
            SharedPreferences prefs = pendingPrefs(app);
            String packageName = prefs.getString(KEY_PENDING_PACKAGE, null);
            if (packageName == null || packageName.isEmpty()) return;
            long when = prefs.getLong(KEY_PENDING_TIME, 0L);
            boolean installed;
            try {
                app.getPackageManager().getPackageInfo(packageName, 0);
                installed = true;
            } catch (PackageManager.NameNotFoundException e) {
                installed = false;
            } catch (Throwable t) {
                // Visibility or package-manager errors: retry on a later sync.
                return;
            }
            if (installed) {
                Log.i(TAG, "Reconciling local WebAPK install after process loss: "
                        + packageName);
                WebApkRegistry.updateAfterInstall(app, packageName);
                clearPending(app, packageName);
            } else if (when > 0L && System.currentTimeMillis() - when > PENDING_MAX_AGE_MS) {
                clearPending(app, packageName);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Pending WebAPK install reconcile skipped", t);
        }
    }
}

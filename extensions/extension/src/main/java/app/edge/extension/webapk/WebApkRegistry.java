package app.edge.extension.webapk;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Persists locally minted WebAPKs into the SharedPreferences schema used by Edge's
 * WebappRegistry. All entry points are defensive: the install callback runs inside a
 * PackageInstaller BroadcastReceiver and must never throw.
 */
public final class WebApkRegistry {
    private static final String TAG = WebApkPackageValidator.TAG;

    // Edge/Chromium WebappRegistry SharedPreferences layout (MODE_PRIVATE / mode 0).
    private static final String REGISTRY_PREFS = "webapp_registry";
    private static final String WEBAPP_SET = "webapp_set";
    private static final String WEBAPP_PREFS_PREFIX = "webapp_";
    private static final String WEBAPK_ID_PREFIX = "webapk-";

    // Per-webapp keys written by Edge's jb20.e(...) migration path.
    private static final int SCHEMA_VERSION = 3;
    private static final String KEY_URL = "url";
    private static final String KEY_SCOPE = "scope";
    private static final String KEY_VERSION = "version";
    private static final String KEY_PACKAGE_NAME = "webapk_package_name";
    private static final String KEY_MANIFEST_URL = "webapk_manifest_url";
    private static final String KEY_MANIFEST_ID = "webapk_manifest_id";
    private static final String KEY_VERSION_CODE = "webapk_version_code";
    private static final String KEY_INSTALL_TIMESTAMP = "webapk_install_timestamp";
    private static final String KEY_LOCAL_REGISTRATION_TIMESTAMP = "local_registration_timestamp";
    private static final String KEY_LAST_USED = "last_used";
    private static final String KEY_UNINSTALL_TIMESTAMP = "webapk_uninstall_timestamp";

    // Metadata keys emitted by WebApkManifestWriter.
    private static final String META_START_URL = WebApkPackageValidator.META_START_URL;
    private static final String META_SCOPE = WebApkPackageValidator.META_SCOPE;
    private static final String META_MANIFEST_URL =
            "org.chromium.webapk.shell_apk.webManifestUrl";
    private static final String META_MANIFEST_ID =
            "org.chromium.webapk.shell_apk.webManifestId";

    private WebApkRegistry() {}

    /** Returns the WebappRegistry ID Edge uses for an installed WebAPK package. */
    public static String webappIdForPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        return WEBAPK_ID_PREFIX + packageName;
    }

    /**
     * Persists a locally installed WebAPK and adds its ID to webapp_set. Safe to call from
     * the PackageInstaller broadcast receiver; never throws.
     */
    public static void updateAfterInstall(Context context, String packageName) {
        try {
            if (context == null || packageName == null || packageName.isEmpty()) {
                Log.w(TAG, "Skipping WebAPK registry update: missing context or package");
                return;
            }
            Context app = context.getApplicationContext();
            if (app == null) app = context;

            PackageManager pm = app.getPackageManager();
            if (pm == null) {
                Log.w(TAG, "Skipping WebAPK registry update: no PackageManager");
                return;
            }

            PackageInfo info;
            try {
                info = pm.getPackageInfo(packageName, PackageManager.GET_META_DATA);
            } catch (PackageManager.NameNotFoundException e) {
                Log.w(TAG, "Skipping WebAPK registry update: package not found " + packageName);
                return;
            }
            ApplicationInfo ai = info.applicationInfo;
            Bundle meta = ai != null ? ai.metaData : null;
            if (meta == null) {
                Log.w(TAG, "Skipping WebAPK registry update: no metadata for " + packageName);
                return;
            }

            String startUrl = metadataString(meta, META_START_URL);
            if (startUrl == null || startUrl.isEmpty()) {
                Log.w(TAG, "Skipping WebAPK registry update: missing startUrl for "
                        + packageName);
                return;
            }
            String scope = metadataString(meta, META_SCOPE);
            if (scope == null || scope.isEmpty()) scope = defaultScope(startUrl);
            if (scope == null || scope.isEmpty()) {
                Log.w(TAG, "Skipping WebAPK registry update: missing scope for " + packageName);
                return;
            }
            String manifestUrl = metadataString(meta, META_MANIFEST_URL);
            if (manifestUrl == null) manifestUrl = "";
            String manifestId = metadataString(meta, META_MANIFEST_ID);
            if (manifestId == null || manifestId.isEmpty()) manifestId = startUrl;

            String webappId = webappIdForPackage(packageName);
            if (webappId == null) return;

            long now = System.currentTimeMillis();
            long installTimestamp = info.firstInstallTime > 0L ? info.firstInstallTime : now;
            int versionCode = versionCodeOf(info);

            SharedPreferences webappPrefs = app.getSharedPreferences(
                    WEBAPP_PREFS_PREFIX + webappId, Context.MODE_PRIVATE);
            SharedPreferences.Editor webappEditor = webappPrefs.edit();
            webappEditor.putString(KEY_URL, startUrl);
            webappEditor.putString(KEY_SCOPE, scope);
            webappEditor.putInt(KEY_VERSION, SCHEMA_VERSION);
            webappEditor.putString(KEY_PACKAGE_NAME, packageName);
            webappEditor.putString(KEY_MANIFEST_URL, manifestUrl);
            webappEditor.putString(KEY_MANIFEST_ID, manifestId);
            webappEditor.putInt(KEY_VERSION_CODE, versionCode);
            webappEditor.putLong(KEY_INSTALL_TIMESTAMP, installTimestamp);
            webappEditor.putLong(KEY_LOCAL_REGISTRATION_TIMESTAMP, now);
            webappEditor.putLong(KEY_LAST_USED, now);
            webappEditor.remove(KEY_UNINSTALL_TIMESTAMP);
            commitOrWarn(webappEditor, WEBAPP_PREFS_PREFIX + webappId);

            SharedPreferences registryPrefs = app.getSharedPreferences(
                    REGISTRY_PREFS, Context.MODE_PRIVATE);
            Set<String> ids = readWebappSet(registryPrefs);
            if (ids == null) {
                Log.w(TAG, "Skipping webapp_set update: unable to read existing IDs");
                return;
            }
            ids.add(webappId);
            commitOrWarn(registryPrefs.edit().putStringSet(WEBAPP_SET, ids),
                    REGISTRY_PREFS + "/" + WEBAPP_SET);

            Log.i(TAG, "Registered local WebAPK " + packageName + " as " + webappId);
            notifyLiveRegistryAfterInstall(packageName);
        } catch (Throwable t) {
            Log.e(TAG, "Local WebAPK registry update failed for " + packageName, t);
        }
    }

    private static final AtomicBoolean SYNC_QUEUED = new AtomicBoolean(false);
    private static boolean syncingOnMain = false;

    /**
     * Mirrors persisted local WebAPK entries into Edge's live in-memory WebappRegistry,
     * prunes entries for uninstalled local packages and reconciles interrupted installs.
     * Called from the bytecode hook at the start of WebappRegistry.g(String), and after
     * local installs so the running Edge process sees the new entry without restarting.
     * Edge's live maps and listeners are main-thread only, so off-main calls are posted.
     * Never throws: missing fields/methods simply leave Edge's stock state untouched.
     */
    public static void syncLocalRegistry(final Object registry) {
        if (registry == null) return;
        Looper main = Looper.getMainLooper();
        if (main != null && Looper.myLooper() != main) {
            if (SYNC_QUEUED.compareAndSet(false, true)) {
                new Handler(main).post(new Runnable() {
                    @Override
                    public void run() {
                        SYNC_QUEUED.set(false);
                        syncLocalRegistryOnMain(registry);
                    }
                });
            }
            return;
        }
        syncLocalRegistryOnMain(registry);
    }

    private static void syncLocalRegistryOnMain(Object registry) {
        if (registry == null || syncingOnMain) return;
        syncingOnMain = true;
        try {
            Context context = appContext();
            if (context != null) {
                WebApkInstaller.reconcilePendingInstall(context);
                pruneUninstalledLocalPackages(context, registry);
            }
            mirrorPersistedEntries(registry);
        } catch (Throwable t) {
            Log.w(TAG, "Live WebappRegistry sync skipped", t);
        } finally {
            syncingOnMain = false;
        }
    }

    private static void pruneUninstalledLocalPackages(Context context, Object registry) {
        try {
            Class<?> cls = registry.getClass();
            Object eObj = readField(registry, cls, "e");
            if (!(eObj instanceof SharedPreferences)) return;
            Set<String> ids = readWebappSet((SharedPreferences) eObj);
            if (ids == null || ids.isEmpty()) return;
            PackageManager pm = context.getPackageManager();
            if (pm == null) return;
            String prefix = context.getPackageName() + ".webapk.";
            List<String> stale = new ArrayList<>();
            for (String id : ids) {
                if (id == null || !id.startsWith(WEBAPK_ID_PREFIX)) continue;
                String packageName = id.substring(WEBAPK_ID_PREFIX.length());
                if (!packageName.startsWith(prefix)) continue;
                try {
                    pm.getPackageInfo(packageName, 0);
                } catch (PackageManager.NameNotFoundException e) {
                    stale.add(packageName);
                } catch (Throwable ignored) {
                    // Transient/visibility errors: keep the entry rather than prune wrongly.
                }
            }
            for (String packageName : stale) {
                Log.i(TAG, "Pruning stale local WebAPK registry entry for " + packageName);
                removePackage(context, packageName);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Stale local WebAPK prune skipped", t);
        }
    }

    private static void mirrorPersistedEntries(Object registry) {
        try {
            Class<?> cls = registry.getClass();
            Object cObj = readField(registry, cls, "c");
            if (!(cObj instanceof Map<?, ?>)) return;
            Map<Object, Object> entries = castMap(cObj);
            Object eObj = readField(registry, cls, "e");
            if (!(eObj instanceof SharedPreferences)) return;
            SharedPreferences registryPrefs = (SharedPreferences) eObj;
            Set<String> ids = readWebappSet(registryPrefs);
            if (ids == null || ids.isEmpty()) return;

            Object dObj = readField(registry, cls, "d");
            Map<Object, Object> pending = dObj instanceof Map<?, ?> ? castMap(dObj) : null;

            boolean entriesChanged = false;
            boolean pendingChanged = false;
            for (String id : ids) {
                if (!isLocalRegistryId(id)) continue;
                Object entry = entries.get(id);
                if (entry == null) {
                    entry = createWebappEntry(cls, id);
                    if (entry == null) continue;
                    entries.put(id, entry);
                    entriesChanged = true;
                }
                if (pending != null) {
                    String manifestId = readManifestId(entry);
                    if (manifestId != null
                            && PENDING_PLACEHOLDER.equals(pending.get(manifestId))) {
                        pending.remove(manifestId);
                        pendingChanged = true;
                    }
                }
            }
            if (entriesChanged) invokeNoArg(registry, "h");
            if (pendingChanged) invokeNoArg(registry, "i");
            if (entriesChanged || pendingChanged) {
                Log.i(TAG, "Synchronized live Edge WebappRegistry (entries="
                        + entriesChanged + ", pending=" + pendingChanged + ")");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Live WebappRegistry sync skipped", t);
        }
    }

    private static Context appContext() {
        try {
            ClassLoader loader = WebApkRegistry.class.getClassLoader();
            Class<?> holder = Class.forName("c77", false, loader);
            Field field = holder.getDeclaredField("a");
            field.setAccessible(true);
            Object value = field.get(null);
            if (value instanceof Context) return (Context) value;
        } catch (Throwable ignored) {
            // Reflection target may differ on future Edge builds.
        }
        return null;
    }

    private static final String PENDING_PLACEHOLDER = "pending_placeholder";

    private static boolean isLocalRegistryId(String id) {
        if (id == null || !id.startsWith(WEBAPK_ID_PREFIX)) return false;
        String packageName = id.substring(WEBAPK_ID_PREFIX.length());
        return packageName.contains(".webapk.") && !packageName.startsWith("org.chromium.webapk");
    }

    private static Object readField(Object target, Class<?> cls, String name) {
        try {
            Field field = cls.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> castMap(Object value) {
        return (Map<Object, Object>) value;
    }

    private static Object createWebappEntry(Class<?> registryClass, String id) {
        try {
            ClassLoader loader = registryClass.getClassLoader();
            Class<?> entryClass = Class.forName("jb20", false, loader);
            Method factory = entryClass.getMethod("c", String.class);
            factory.setAccessible(true);
            return factory.invoke(null, id);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to create WebappRegistry entry for " + id, t);
            return null;
        }
    }

    private static String readManifestId(Object entry) {
        try {
            Field prefsField = entry.getClass().getDeclaredField("b");
            prefsField.setAccessible(true);
            Object prefs = prefsField.get(entry);
            if (prefs instanceof SharedPreferences) {
                return ((SharedPreferences) prefs).getString(KEY_MANIFEST_ID, null);
            }
        } catch (Throwable ignored) {
            // Defensive: structural mismatch leaves pending state untouched.
        }
        return null;
    }

    private static void invokeNoArg(Object target, String methodName) {
        try {
            Method method = target.getClass().getDeclaredMethod(methodName);
            method.setAccessible(true);
            method.invoke(target);
        } catch (Throwable ignored) {
            // Listener notification is best-effort.
        }
    }

    private static Object liveRegistry() {
        try {
            ClassLoader loader = WebApkRegistry.class.getClassLoader();
            Class<?> holder = Class.forName("ic20", false, loader);
            Field field = holder.getDeclaredField("a");
            field.setAccessible(true);
            return field.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void notifyLiveRegistryAfterInstall(String packageName) {
        try {
            Object registry = liveRegistry();
            if (registry != null) syncLocalRegistry(registry);
        } catch (Throwable t) {
            Log.w(TAG, "Live WebappRegistry update skipped for " + packageName, t);
        }
    }

    private static void notifyLiveRegistryAfterRemove(final String packageName,
            final String webappId) {
        Looper main = Looper.getMainLooper();
        if (main != null && Looper.myLooper() != main) {
            new Handler(main).post(new Runnable() {
                @Override
                public void run() {
                    removeFromLiveRegistryOnMain(packageName, webappId);
                }
            });
            return;
        }
        removeFromLiveRegistryOnMain(packageName, webappId);
    }

    private static void removeFromLiveRegistryOnMain(String packageName, String webappId) {
        try {
            Object registry = liveRegistry();
            if (registry == null) return;
            Class<?> cls = registry.getClass();
            Object cObj = readField(registry, cls, "c");
            Object dObj = readField(registry, cls, "d");
            boolean removed = false;
            if (cObj instanceof Map<?, ?>) {
                Map<Object, Object> entries = castMap(cObj);
                Object entry = entries.remove(webappId);
                removed = entry != null;
                String manifestId = entry != null ? readManifestId(entry) : null;
                if (dObj instanceof Map<?, ?> && manifestId != null) {
                    Map<Object, Object> pending = castMap(dObj);
                    Object mapped = pending.get(manifestId);
                    if (PENDING_PLACEHOLDER.equals(mapped) || packageName.equals(mapped)) {
                        pending.remove(manifestId);
                    }
                }
            }
            if (removed) {
                invokeNoArg(registry, "h");
                invokeNoArg(registry, "i");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Live WebappRegistry removal skipped for " + packageName, t);
        }
    }

    /**
     * Removes persisted registry state for an uninstalled local WebAPK and updates Edge's
     * live WebappRegistry maps on the main thread (posting if necessary); a restart also
     * clears any cached jb20 instance.
     */
    public static void removePackage(Context context, String packageName) {
        try {
            if (context == null || packageName == null || packageName.isEmpty()) {
                Log.w(TAG, "Skipping WebAPK registry removal: missing context or package");
                return;
            }
            String webappId = webappIdForPackage(packageName);
            if (webappId == null) return;
            Context app = context.getApplicationContext();
            if (app == null) app = context;

            SharedPreferences registryPrefs = app.getSharedPreferences(
                    REGISTRY_PREFS, Context.MODE_PRIVATE);
            Set<String> ids = readWebappSet(registryPrefs);
            if (ids != null && ids.remove(webappId)) {
                commitOrWarn(registryPrefs.edit().putStringSet(WEBAPP_SET, ids),
                        REGISTRY_PREFS + "/" + WEBAPP_SET);
            }

            SharedPreferences webappPrefs = app.getSharedPreferences(
                    WEBAPP_PREFS_PREFIX + webappId, Context.MODE_PRIVATE);
            if (!webappPrefs.getAll().isEmpty()) {
                commitOrWarn(webappPrefs.edit().clear(), WEBAPP_PREFS_PREFIX + webappId);
            }
            Log.i(TAG, "Removed local WebAPK registry entry: " + webappId);
            notifyLiveRegistryAfterRemove(packageName, webappId);
        } catch (Throwable t) {
            Log.e(TAG, "Local WebAPK registry cleanup failed for " + packageName, t);
        }
    }

    private static String metadataString(Bundle meta, String key) {
        if (meta == null || key == null) return null;
        try {
            Object value = meta.get(key);
            if (value instanceof String) return (String) value;
            if (value instanceof CharSequence) return value.toString();
        } catch (Throwable t) {
            Log.w(TAG, "Unable to read WebAPK metadata " + key, t);
        }
        return null;
    }

    private static String defaultScope(String startUrl) {
        try {
            Uri uri = Uri.parse(startUrl);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || scheme.isEmpty() || host == null || host.isEmpty()) {
                return null;
            }
            int port = uri.getPort();
            String authority = port >= 0 ? host + ":" + port : host;
            return scheme + "://" + authority + "/";
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static int versionCodeOf(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return (int) info.getLongVersionCode();
        }
        return info.versionCode;
    }

    /** Returns a mutable copy of webapp_set, or null if the existing value cannot be read. */
    private static Set<String> readWebappSet(SharedPreferences prefs) {
        try {
            Map<String, ?> all = prefs.getAll();
            Object value = all.get(WEBAPP_SET);
            if (value == null) return new HashSet<>();
            if (!(value instanceof Set<?>)) {
                Log.w(TAG, "webapp_set has unexpected type: " + value.getClass().getName());
                return null;
            }
            Set<String> copy = new HashSet<>();
            for (Object item : (Set<?>) value) {
                if (item instanceof String) {
                    String id = (String) item;
                    if (!id.isEmpty()) copy.add(id);
                }
            }
            return copy;
        } catch (Throwable t) {
            Log.w(TAG, "Unable to read webapp_set", t);
            return null;
        }
    }

    private static void commitOrWarn(SharedPreferences.Editor editor, String label) {
        try {
            if (!editor.commit()) {
                Log.w(TAG, "Failed to persist SharedPreferences: " + label);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to persist SharedPreferences: " + label, t);
        }
    }
}

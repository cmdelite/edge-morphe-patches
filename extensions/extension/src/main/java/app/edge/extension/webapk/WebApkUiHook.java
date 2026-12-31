package app.edge.extension.webapk;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * UI-flow interception for the local WebAPK installer.
 *
 * Hooked from Edge's add-to-homescreen dispatcher and coordinator. In Edge 159 the
 * dispatcher's fourth flow type argument is 2 for the full install flow (WebAPK/PWA)
 * and 1 for the shortcut flow. Only the install flow on an http(s) page is taken over;
 * shortcut and unsupported cases fall back to Edge's stock behaviour.
 */
public final class WebApkUiHook {
    private static final String TAG = "EdgeLocalWebApkUi";

    /** Flow type passed to the add-to-homescreen dispatcher/coordinator for installs. */
    private static final int TYPE_INSTALL = 2;

    private WebApkUiHook() {}

    /**
     * Called at the start of Edge's add-to-homescreen dispatcher
     * ({@code su0.a(tg5, WindowAndroid, trl, Tab, int)Z} in Edge 159).
     *
     * @param contextHolder activity/context passed by the dispatcher ({@code tg5})
     * @param tab Chromium Tab whose URL and title drive the local WebAPK build
     * @param type flow type; 2 is the install flow, 1 is the shortcut flow
     * @return true when the local installer took over the flow
     */
    @SuppressWarnings("unused")
    public static boolean handleTabInstall(Object contextHolder, Object tab, int type) {
        if (type != TYPE_INSTALL || tab == null) {
            return false;
        }
        Context context = asContext(contextHolder);
        String url = null;
        String title = null;
        try {
            if (context == null) {
                context = asContext(invokeNoArg(tab, "getContext"));
            }
            url = gurlToString(invokeNoArg(tab, "getUrl"));
            title = stringOf(invokeNoArg(tab, "getTitle"));
        } catch (Throwable t) {
            Log.w(TAG, "Unable to read tab URL/title for local WebAPK", t);
        }
        return startLocalInstall(context, url, title);
    }

    /**
     * Called at the start of {@code AddToHomescreenCoordinator.a(int)}. This also covers
     * callers that construct the coordinator directly (the omnibox install button).
     *
     * @param coordinator the AddToHomescreenCoordinator instance
     * @param type flow type; 2 is the install flow, 1 is the shortcut flow
     * @return true when the local installer took over the flow
     */
    @SuppressWarnings("unused")
    public static boolean handleCoordinatorFlow(Object coordinator, int type) {
        if (type != TYPE_INSTALL || coordinator == null) {
            return false;
        }
        Context context = null;
        Object webContents = null;
        String url = null;
        String title = null;
        try {
            context = findContext(coordinator);
            webContents = findWebContents(coordinator);
            if (webContents != null) {
                url = gurlToString(invokeNoArg(
                        webContents, "O", "z", "getUrl", "getVisibleUrl", "getLastCommittedUrl"));
                title = stringOf(invokeNoArg(webContents, "getTitle"));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to read coordinator URL/title for local WebAPK", t);
        }
        return startLocalInstall(context, url, title);
    }

    private static boolean startLocalInstall(Context context, String url, String title) {
        if (context == null) {
            return false;
        }
        // Only take over the install flow for safe public http(s) URLs the fetcher can
        // actually handle; otherwise leave stock Edge's flow untouched.
        String canonicalUrl = WebApkPackageValidator.canonicalizeUrl(url);
        if (canonicalUrl == null) {
            return false;
        }
        try {
            WebApkInstaller.installFromUrl(context, canonicalUrl, title);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Unable to start local WebAPK install", t);
            return false;
        }
    }

    private static Context asContext(Object value) {
        return value instanceof Context ? (Context) value : null;
    }

    private static String stringOf(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static Context findContext(Object coordinator) {
        for (Field field : coordinator.getClass().getDeclaredFields()) {
            if (!Context.class.isAssignableFrom(field.getType())) {
                continue;
            }
            Object value = readField(field, coordinator);
            if (value instanceof Context) {
                return (Context) value;
            }
        }
        return null;
    }

    private static Object findWebContents(Object coordinator) {
        Field[] fields = coordinator.getClass().getDeclaredFields();
        for (Field field : fields) {
            if (!isWebContentsType(field.getType())) {
                continue;
            }
            Object value = readField(field, coordinator);
            if (value != null) {
                return value;
            }
        }
        // Structural fallback if the WebContents interface is ever renamed: pick an object
        // field that exposes both a title accessor and a URL accessor.
        for (Field field : fields) {
            if (field.getType().isPrimitive() || Context.class.isAssignableFrom(field.getType())) {
                continue;
            }
            Object value = readField(field, coordinator);
            if (value != null && looksLikeWebContents(value)) {
                return value;
            }
        }
        return null;
    }

    private static boolean isWebContentsType(Class<?> type) {
        String name = type.getName();
        return "org.chromium.content_public.browser.WebContents".equals(name)
                || name.endsWith(".WebContents");
    }

    private static boolean looksLikeWebContents(Object value) {
        Class<?> type = value.getClass();
        if (findNoArgMethod(type, "getTitle") == null) {
            return false;
        }
        return findNoArgMethod(type, "O") != null
                || findNoArgMethod(type, "z") != null
                || findNoArgMethod(type, "getUrl") != null;
    }

    private static Object readField(Field field, Object owner) {
        try {
            field.setAccessible(true);
            return field.get(owner);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String gurlToString(Object gurl) {
        if (gurl == null) {
            return null;
        }
        if (gurl instanceof String) {
            return (String) gurl;
        }
        String result = stringOf(invokeNoArg(gurl, "k", "getSpec"));
        if (result != null && !result.isEmpty()) {
            return result;
        }
        result = stringOf(invokeNoArg(gurl, "l", "getPossiblyInvalidSpec"));
        if (result != null && !result.isEmpty()) {
            return result;
        }
        // GURL keeps its spec in a String field; fall back to it if the accessors change.
        try {
            for (Field field : gurl.getClass().getDeclaredFields()) {
                if (field.getType() == String.class) {
                    Object value = readField(field, gurl);
                    if (value instanceof String) {
                        return (String) value;
                    }
                }
            }
        } catch (Throwable ignored) {
            // Ignore and report no URL below.
        }
        return null;
    }

    private static Object invokeNoArg(Object target, String... methodNames) {
        if (target == null) {
            return null;
        }
        for (String name : methodNames) {
            Method method = findNoArgMethod(target.getClass(), name);
            if (method == null) {
                continue;
            }
            try {
                method.setAccessible(true);
                Object result = method.invoke(target);
                if (result != null) {
                    return result;
                }
            } catch (Throwable ignored) {
                // Try the next candidate accessor.
            }
        }
        return null;
    }

    private static Method findNoArgMethod(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod(name);
                if (method.getParameterTypes().length == 0) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                // Continue with interfaces and superclasses.
            }
            for (Class<?> iface : current.getInterfaces()) {
                Method method = findNoArgMethod(iface, name);
                if (method != null) {
                    return method;
                }
            }
        }
        return null;
    }
}

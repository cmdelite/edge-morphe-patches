package app.edge.extension.webapk;

import android.content.Context;
import android.util.Log;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * UI-flow interception for the local WebAPK installer.
 *
 * Hooked from Edge's add-to-homescreen dispatcher/coordinator and from the two native
 * install entry points used by site-triggered PWA installs:
 *   - PwaBottomSheetController.onClick (beforeinstallprompt / prompt() bottom sheet);
 *   - the add-to-homescreen dialog positive action (qt.m in Edge 159), used by the
 *     app-banner fallback flow.
 * In Edge 159 the dispatcher's fourth flow type argument is 2 for the full install flow
 * (WebAPK/PWA) and 1 for the shortcut flow. Only install flows on safe http(s) pages are
 * taken over; shortcuts, native apps, TWA and unsupported cases fall back to Edge's stock
 * native behaviour (including the native J.N#VJO call where one would normally run).
 */
public final class WebApkUiHook {
    private static final String TAG = "EdgeLocalWebApkUi";

    /** Flow type passed to the add-to-homescreen dispatcher/coordinator for installs. */
    private static final int TYPE_INSTALL = 2;

    /** Chromium AppType values for WebAPK installs (add_to_homescreen_params.h). */
    private static final int APP_TYPE_WEBAPK = 1;
    private static final int APP_TYPE_WEBAPK_DIY = 3;

    /** Native entry points in {@code J.N#VJO(int, long, Object)} (Edge 159). */
    private static final int STOCK_PWA_BOTTOM_SHEET_INSTALL = 0x11f;
    private static final int STOCK_MEDIATOR_INSTALL = 0x11e;

    private static final String NATIVE_BRIDGE_CLASS = "J.N";
    private static final String NATIVE_BRIDGE_METHOD = "VJO";

    /**
     * Ask the live page for the manifest link it actually selected. Install pages can swap
     * the manifest link client-side (Comix switches between standalone and fullscreen
     * manifests via ?mode=fullscreen), so fetching the raw HTML would pick the wrong manifest.
     * The callback receives a JSON object; if the renderer is unavailable the timeout below
     * falls back to the raw HTML manifest extraction in WebApkFetcher.
     */
    private static final String MANIFEST_HREF_SCRIPT =
            "(function(){try{var l=document.querySelector('link[rel=\"manifest\"]');"
                    + "return {href:l&&l.href?l.href:''};}catch(e){return {href:''};}})()";
    private static final long MANIFEST_RESOLVE_TIMEOUT_MS = 1200L;

    /**
     * WindowAndroid -> WebContents for the app-banner dialog flow. Both sides are weak so a
     * closed dialog or destroyed window cannot be kept alive by this cache.
     */
    private static final Map<Object, WeakReference<Object>> APP_BANNER_WEB_CONTENTS =
            Collections.synchronizedMap(new WeakHashMap<Object, WeakReference<Object>>());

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
        return startLocalInstall(context, url, title, null);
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
                url = webContentsUrl(webContents);
                title = webContentsTitle(webContents);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to read coordinator URL/title for local WebAPK", t);
        }
        return startLocalInstall(context, url, title, webContents);
    }

    /**
     * Called at the entry of {@code AddToHomescreenCoordinator.initMvcAndReturnMediator(WebContents)}
     * from the app-banner flow. Remembers which WebContents the upcoming mediator dialog
     * belongs to, keyed weakly by its WindowAndroid.
     */
    @SuppressWarnings("unused")
    public static void rememberAppBannerWebContents(Object webContents) {
        if (webContents == null) {
            return;
        }
        try {
            Object windowAndroid = invokeNoArg(webContents, "B1", "getWindowAndroid");
            if (windowAndroid == null) {
                return;
            }
            synchronized (APP_BANNER_WEB_CONTENTS) {
                APP_BANNER_WEB_CONTENTS.put(windowAndroid, new WeakReference<Object>(webContents));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to remember app-banner WebContents", t);
        }
    }

    /**
     * Replaces the install-button {@code J.N.VJO(0x11f, ptr, webContents)} call in
     * {@code PwaBottomSheetController.onClick}. The sheet is only shown by Chromium for
     * installable PWAs, so every safe http(s) page reaching here is a WebAPK install. Falls
     * back to the stock native call if the local installer cannot handle the page or the
     * Android context cannot be resolved.
     */
    @SuppressWarnings("unused")
    public static void handlePwaBottomSheetInstall(Object controller, long nativePtr, Object webContents) {
        boolean handled = false;
        try {
            Context context = findContext(controller);
            if (context == null) {
                context = contextFromWebContents(webContents);
            }
            handled = startLocalInstall(
                    context, webContentsUrl(webContents), webContentsTitle(webContents), webContents);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to intercept PWA bottom-sheet install", t);
        }
        if (!handled) {
            invokeStockVjo(STOCK_PWA_BOTTOM_SHEET_INSTALL, nativePtr, webContents);
        }
    }

    /**
     * Replaces the {@code J.N.VJO(0x11e, ptr, title)} call in the add-to-homescreen dialog's
     * positive action ({@code qt.m(PropertyModel, int)} in Edge 159). Only WebAPK (type 1)
     * and WebAPK_DIY (type 3) web app installs are taken over; native apps, shortcuts and
     * TWA keep using the stock native call.
     */
    @SuppressWarnings("unused")
    public static void handleMediatorAdd(Object dialog, long nativePtr, Object titleArg) {
        boolean handled = false;
        try {
            Object mediator = findMediator(dialog);
            Object propertyModel = mediator == null
                    ? null : findFieldValueByTypeName(mediator, "PropertyModel");
            Object windowAndroid = mediator == null
                    ? null : findFieldValueByTypeName(mediator, "WindowAndroid");
            int appType = readAppType(propertyModel);
            if (appType == APP_TYPE_WEBAPK || appType == APP_TYPE_WEBAPK_DIY) {
                Object webContents = webContentsFromMediator(mediator, windowAndroid);
                Context context = contextFromWindowAndroid(windowAndroid);
                if (context == null) {
                    context = findContext(dialog);
                }
                if (context == null) {
                    context = contextFromWebContents(webContents);
                }
                String title = stringOf(titleArg);
                if (title == null || title.trim().isEmpty()) {
                    title = webContentsTitle(webContents);
                }
                handled = startLocalInstall(context, webContentsUrl(webContents), title, webContents);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to intercept add-to-homescreen dialog install", t);
        }
        if (!handled) {
            invokeStockVjo(STOCK_MEDIATOR_INSTALL, nativePtr, titleArg);
        }
    }

    private static boolean startLocalInstall(
            final Context context, String url, final String title, Object webContents) {
        if (context == null) {
            return false;
        }
        // Only take over the install flow for safe public http(s) URLs the fetcher can
        // actually handle; otherwise leave stock Edge's flow untouched.
        final String canonicalUrl = WebApkPackageValidator.canonicalizeUrl(url);
        if (canonicalUrl == null) {
            return false;
        }
        if (webContents == null) {
            try {
                WebApkInstaller.installFromUrl(context, canonicalUrl, title);
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "Unable to start local WebAPK install", t);
                return false;
            }
        }

        final CountDownLatch latch = new CountDownLatch(1);
        final String[] manifestHref = new String[1];
        final AtomicBoolean delivered = new AtomicBoolean(false);
        try {
            if (!requestManifestHref(webContents, manifestHref, latch, delivered)) {
                WebApkInstaller.installFromUrl(context, canonicalUrl, title);
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to query page manifest link, using page URL", t);
            try {
                WebApkInstaller.installFromUrl(context, canonicalUrl, title);
                return true;
            } catch (Throwable installError) {
                Log.e(TAG, "Unable to start local WebAPK install", installError);
                return false;
            }
        }

        // The JavaScript callback is delivered on the UI thread; wait on a worker so the
        // click handler returns immediately. The timeout keeps installs working when the
        // renderer cannot run JavaScript (for example the x86_64 emulator).
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    latch.await(MANIFEST_RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ignored) {
                    // Fall through with whatever was resolved.
                }
                String href = manifestHref[0];
                if (href != null && !href.trim().isEmpty()) {
                    Log.i(TAG, "Using page-selected manifest " + href);
                }
                try {
                    WebApkInstaller.installFromUrl(context, canonicalUrl, title, href);
                } catch (Throwable t) {
                    Log.e(TAG, "Unable to start local WebAPK install", t);
                }
            }
        }, "EdgeLocalWebApkManifest");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    /**
     * Invokes {@code WebContents.I1(script, JavaScriptCallback)} reflectively so the
     * extension does not compile against Edge's Chromium classes. Returns false if the
     * WebContents implementation does not expose the expected evaluation method.
     */
    private static boolean requestManifestHref(
            Object webContents,
            final String[] manifestHref,
            final CountDownLatch latch,
            final AtomicBoolean delivered) throws Exception {
        ClassLoader loader = WebApkUiHook.class.getClassLoader();
        Class<?> callbackType = Class.forName(
                "org.chromium.content_public.browser.JavaScriptCallback", false, loader);
        Class<?> webContentsType = Class.forName(
                "org.chromium.content_public.browser.WebContents", false, loader);
        if (!webContentsType.isInstance(webContents)) {
            return false;
        }
        Object callback = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {callbackType},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if (method.getDeclaringClass() == Object.class) {
                            if ("equals".equals(method.getName())) {
                                return Boolean.valueOf(proxy == args[0]);
                            }
                            if ("hashCode".equals(method.getName())) {
                                return Integer.valueOf(System.identityHashCode(proxy));
                            }
                            if ("toString".equals(method.getName())) {
                                return "EdgeLocalWebApkManifestCallback";
                            }
                        }
                        if (args != null && args.length == 1 && args[0] instanceof String
                                && delivered.compareAndSet(false, true)) {
                            manifestHref[0] = parseManifestHref((String) args[0]);
                            latch.countDown();
                        }
                        return null;
                    }
                });
        Method evaluate = webContentsType.getMethod("I1", String.class, callbackType);
        evaluate.invoke(webContents, MANIFEST_HREF_SCRIPT, callback);
        return true;
    }

    private static String parseManifestHref(String result) {
        if (result == null) {
            return null;
        }
        String trimmed = result.trim();
        if (trimmed.isEmpty() || "null".equals(trimmed)) {
            return null;
        }
        try {
            Object parsed = new JSONTokener(trimmed).nextValue();
            String href = null;
            if (parsed instanceof JSONObject) {
                href = ((JSONObject) parsed).optString("href", "");
            } else if (parsed instanceof String) {
                href = (String) parsed;
            }
            if (href != null) {
                href = href.trim();
                return href.isEmpty() ? null : href;
            }
        } catch (Throwable ignored) {
            // Fall through to the plain-string check.
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        return null;
    }

    private static Context asContext(Object value) {
        return value instanceof Context ? (Context) value : null;
    }

    private static String stringOf(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static Context findContext(Object holder) {
        if (holder == null) {
            return null;
        }
        if (holder instanceof Context) {
            return (Context) holder;
        }
        for (Class<?> type = holder.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())
                        || !Context.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                Object value = readField(field, holder);
                if (value instanceof Context) {
                    return (Context) value;
                }
            }
        }
        // Views (for example the inflated add-to-homescreen dialog) expose their Activity
        // through getContext(); other holder objects may keep a weak Context reference.
        for (Class<?> type = holder.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                Object value = readField(field, holder);
                if (value == null) {
                    continue;
                }
                if (value instanceof Reference) {
                    Object referent = ((Reference<?>) value).get();
                    if (referent instanceof Context) {
                        return (Context) referent;
                    }
                    continue;
                }
                Method getContext = findNoArgMethod(value.getClass(), "getContext");
                if (getContext != null
                        && Context.class.isAssignableFrom(getContext.getReturnType())) {
                    try {
                        getContext.setAccessible(true);
                        Object context = getContext.invoke(value);
                        if (context instanceof Context) {
                            return (Context) context;
                        }
                    } catch (Throwable ignored) {
                        // Try the remaining fields.
                    }
                }
            }
        }
        return null;
    }

    private static Context contextFromWindowAndroid(Object windowAndroid) {
        if (windowAndroid == null) {
            return null;
        }
        // WindowAndroid keeps its Activity in a weak reference (field g in Edge 159).
        for (Class<?> type = windowAndroid.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Object value = readField(field, windowAndroid);
                if (value instanceof Reference) {
                    Object referent = ((Reference<?>) value).get();
                    if (referent instanceof Context) {
                        return (Context) referent;
                    }
                }
            }
        }
        return findContext(windowAndroid);
    }

    private static Context contextFromWebContents(Object webContents) {
        if (webContents == null) {
            return null;
        }
        Object windowAndroid = invokeNoArg(webContents, "B1", "getWindowAndroid");
        return contextFromWindowAndroid(windowAndroid);
    }

    private static String webContentsUrl(Object webContents) {
        if (webContents == null) {
            return null;
        }
        return gurlToString(invokeNoArg(
                webContents, "O", "z", "getUrl", "getVisibleUrl", "getLastCommittedUrl"));
    }

    private static String webContentsTitle(Object webContents) {
        return stringOf(invokeNoArg(webContents, "getTitle"));
    }

    private static Object findMediator(Object dialog) {
        if (dialog == null) {
            return null;
        }
        Object direct = findFieldValueByTypeName(dialog, "AddToHomescreenMediator");
        if (direct != null) {
            return direct;
        }
        // Structural fallback: an object that holds both a PropertyModel and a WindowAndroid.
        for (Class<?> type = dialog.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                Object value = readField(field, dialog);
                if (value == null) {
                    continue;
                }
                if (findFieldValueByTypeName(value, "PropertyModel") != null
                        && findFieldValueByTypeName(value, "WindowAndroid") != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static Object findFieldValueByTypeName(Object owner, String typeNameSuffix) {
        if (owner == null || typeNameSuffix == null) {
            return null;
        }
        for (Class<?> type = owner.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                if (field.getType().getName().endsWith(typeNameSuffix)) {
                    Object value = readField(field, owner);
                    if (value != null) {
                        return value;
                    }
                }
            }
        }
        return null;
    }

    private static Object findFieldValue(Object owner, Class<?> wantedType) {
        if (owner == null || wantedType == null) {
            return null;
        }
        for (Class<?> type = owner.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())
                        || !wantedType.isAssignableFrom(field.getType())) {
                    continue;
                }
                Object value = readField(field, owner);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static Object webContentsFromMediator(Object mediator, Object windowAndroid) {
        if (windowAndroid != null) {
            synchronized (APP_BANNER_WEB_CONTENTS) {
                WeakReference<Object> reference = APP_BANNER_WEB_CONTENTS.get(windowAndroid);
                Object remembered = reference == null ? null : reference.get();
                if (remembered != null) {
                    return remembered;
                }
            }
        }
        if (mediator == null) {
            return null;
        }
        // Fallback if the weak cache missed: the mediator's completion callback (a Runnable)
        // holds the AddToHomescreenCoordinator, which in turn holds the WebContents.
        for (Class<?> type = mediator.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Object value = readField(field, mediator);
                if (value == null) {
                    continue;
                }
                if (isWebContentsType(field.getType())) {
                    return value;
                }
                if (value instanceof Runnable) {
                    Object webContents = webContentsField(value);
                    if (webContents != null) {
                        return webContents;
                    }
                }
            }
        }
        return null;
    }

    private static Object webContentsField(Object holder) {
        if (holder == null) {
            return null;
        }
        for (Class<?> type = holder.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !isWebContentsType(field.getType())) {
                    continue;
                }
                Object value = readField(field, holder);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    /**
     * Reads the WebAPK app type from the dialog's PropertyModel. The model map stores the
     * app-type key (rt.e in Edge 159) as the only Integer value; all other keys hold the
     * unset sentinel, strings, booleans, floats or objects. Returns -1 if the shape is
     * ambiguous so callers leave the stock flow alone.
     */
    private static int readAppType(Object propertyModel) {
        Object mapObject = findFieldValue(propertyModel, Map.class);
        if (!(mapObject instanceof Map)) {
            return -1;
        }
        int appType = -1;
        try {
            for (Object entryObject : ((Map<?, ?>) mapObject).entrySet()) {
                if (!(entryObject instanceof Map.Entry)) {
                    continue;
                }
                Object value = ((Map.Entry<?, ?>) entryObject).getValue();
                if (value instanceof Integer) {
                    if (appType != -1) {
                        return -1;
                    }
                    appType = ((Integer) value).intValue();
                }
            }
        } catch (Throwable ignored) {
            return -1;
        }
        return appType;
    }

    private static void invokeStockVjo(int code, long nativePtr, Object argument) {
        try {
            Class<?> bridge = Class.forName(
                    NATIVE_BRIDGE_CLASS, false, WebApkUiHook.class.getClassLoader());
            Method method = bridge.getDeclaredMethod(
                    NATIVE_BRIDGE_METHOD, int.class, long.class, Object.class);
            try {
                method.setAccessible(true);
            } catch (Throwable ignored) {
                // The method is public; invoke directly if setAccessible is refused.
            }
            method.invoke(null, Integer.valueOf(code), Long.valueOf(nativePtr), argument);
        } catch (Throwable t) {
            Log.e(TAG, "Unable to call stock JNI bridge VJO(" + code + ")", t);
        }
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

package app.edge.extension.webapk;

import android.content.Context;

/** Entry points called from patched Edge bytecode. */
public final class WebApkHook {
    private WebApkHook() {}

    /**
     * Called at the start of Edge's WebAPK package validator.
     * Returns -1 to run Edge's original validation, 0 to reject, or 3 to accept a valid
     * locally minted WebAPK (3 skips Edge's shell-version deprecation branch).
     */
    @SuppressWarnings("unused")
    public static int validateLocalPackage(Context context, String packageName) {
        int result = WebApkPackageValidator.validateLocal(context, packageName);
        if (result >= 0) {
            android.util.Log.d(WebApkPackageValidator.TAG,
                    "validateLocalPackage(" + packageName + ") = " + result);
        }
        return result;
    }

    /** True when packageName is a locally minted WebAPK for this Edge installation. */
    public static boolean isLocalPackage(Context context, String packageName) {
        return WebApkPackageValidator.validateLocal(context, packageName) == 3;
    }
}

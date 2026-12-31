package app.edge.extension.webapk;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;

/** Builds and locally signs a standalone WebAPK shell APK from site metadata. */
public final class WebApkBuilder {
    private WebApkBuilder() {}

    public static String packageNameFor(Context context, WebApkSiteInfo info) {
        String manifestId = normalizedManifestId(info);
        String startUrl = WebApkPackageValidator.canonicalizeUrl(info.startUrl);
        if (startUrl == null) startUrl = info.startUrl == null ? "" : info.startUrl;
        return WebApkSiteInfo.localPackageName(context.getPackageName(), manifestId, startUrl);
    }

    private static String normalizedManifestId(WebApkSiteInfo info) {
        return info.manifestId == null ? "" : info.manifestId.trim();
    }

    public static byte[] buildApk(Context context, WebApkSiteInfo info) throws Exception {
        String startUrl = WebApkPackageValidator.canonicalizeUrl(info.startUrl);
        if (startUrl == null) throw new IllegalArgumentException("Invalid start URL");
        String manifestUrl = WebApkPackageValidator.canonicalizeUrl(info.manifestUrl);
        if (manifestUrl == null) throw new IllegalArgumentException("Invalid manifest URL");
        String scope = WebApkPackageValidator.normalizeScope(info.scope);
        if (scope == null) throw new IllegalArgumentException("Invalid scope");
        String manifestId = normalizedManifestId(info);
        if (manifestId.isEmpty()) throw new IllegalArgumentException("Missing manifest ID");

        WebApkManifestWriter.WebApkConfig cfg = new WebApkManifestWriter.WebApkConfig();
        cfg.packageName = WebApkSiteInfo.localPackageName(
                context.getPackageName(), manifestId, startUrl);
        cfg.runtimeHost = context.getPackageName();
        cfg.runtimeHostApplicationName = appLabel(context, context.getPackageName());
        cfg.name = info.name;
        cfg.shortName = info.shortName;
        cfg.hasCustomName = !isBlank(info.name) || !isBlank(info.shortName);
        cfg.startUrl = startUrl;
        cfg.scope = scope;
        cfg.manifestUrl = manifestUrl;
        cfg.manifestId = manifestId;
        cfg.displayMode = info.displayMode;
        cfg.orientation = info.orientation;
        cfg.themeColor = info.themeColor;
        cfg.darkThemeColor = info.darkThemeColor;
        cfg.backgroundColor = info.backgroundColor;
        cfg.darkBackgroundColor = info.darkBackgroundColor;

        WebApkPackageValidator.ParsedHttpUrl scopeUrl =
                WebApkPackageValidator.parseHttpUrl(scope);
        if (scopeUrl == null) throw new IllegalArgumentException("Invalid scope");
        cfg.scopeScheme = scopeUrl.scheme;
        cfg.scopeHost = scopeUrl.ipv6 ? "[" + scopeUrl.host + "]" : scopeUrl.host;
        cfg.scopePathPrefix = scopeUrl.pathOrRoot();
        cfg.scopePort = scopeUrl.explicitPort;

        List<WebApkSigner.ZipEntryData> entries = new ArrayList<>();
        entries.add(new WebApkSigner.ZipEntryData("AndroidManifest.xml",
                WebApkManifestWriter.buildManifest(cfg), false));
        entries.add(new WebApkSigner.ZipEntryData("classes.dex", WebApkTemplate.getShellDex(), false));
        entries.add(new WebApkSigner.ZipEntryData("resources.arsc", WebApkTemplate.getResourcesArsc(), true));
        entries.add(new WebApkSigner.ZipEntryData("res/mipmap-xxxhdpi-v4/ic_launcher.png",
                info.iconPng, true));
        return WebApkSigner.buildAndSignApk(entries);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String appLabel(Context context, String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Throwable ignored) {
        }
        return "Microsoft Edge";
    }
}

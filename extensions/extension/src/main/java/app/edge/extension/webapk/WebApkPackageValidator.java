package app.edge.extension.webapk;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Bundle;
import android.os.PatternMatcher;
import android.util.Log;

import java.net.IDN;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Strict validator for locally minted Edge WebAPKs. */
public final class WebApkPackageValidator {
    public static final String META_START_URL = "org.chromium.webapk.shell_apk.startUrl";
    public static final String META_SCOPE = "org.chromium.webapk.shell_apk.scope";
    public static final String META_RUNTIME_HOST = "org.chromium.webapk.shell_apk.runtimeHost";
    public static final String META_MANIFEST_ID = "org.chromium.webapk.shell_apk.webManifestId";
    public static final String META_SHELL_APK_VERSION =
            "org.chromium.webapk.shell_apk.shellApkVersion";
    public static final String LAUNCHER_ACTIVITY = "app.edge.webapk.shell.LauncherActivity";
    /** Intent-filter action that lets Edge discover local WebAPK shells without QUERY_ALL_PACKAGES. */
    public static final String SHELL_QUERY_ACTION = "app.edge.webapk.SHELL";
    public static final String TAG = "EdgeLocalWebApk";

    private static final int MIN_SANE_SHELL_VERSION = 1;
    private static final int MAX_SANE_SHELL_VERSION = 10000;
    private static final int MAX_URL_LENGTH = 8192;

    private WebApkPackageValidator() {}

    public static String localPrefix(Context context) {
        return context.getPackageName() + ".webapk.";
    }

    public static boolean isLocalPackageName(Context context, String packageName) {
        if (context == null || packageName == null) return false;
        String prefix = localPrefix(context);
        return packageName.length() > prefix.length() && packageName.startsWith(prefix);
    }

    private static boolean isSingleApk(PackageInfo info) {
        if (info.splitNames != null && info.splitNames.length > 0) return false;
        ApplicationInfo ai = info.applicationInfo;
        if (ai == null) return false;
        return (ai.splitNames == null || ai.splitNames.length == 0)
                && (ai.splitSourceDirs == null || ai.splitSourceDirs.length == 0)
                && (ai.splitPublicSourceDirs == null || ai.splitPublicSourceDirs.length == 0);
    }

    private static boolean hasLocalSigner(PackageInfo info) {
        Signature[] certs;
        if (info.signingInfo != null) {
            if (info.signingInfo.hasMultipleSigners()) return false;
            certs = info.signingInfo.getApkContentsSigners();
        } else {
            certs = info.signatures;
        }
        if (certs == null || certs.length != 1) return false;
        return Arrays.equals(certs[0].toByteArray(), WebApkTemplate.getCertDer());
    }

    /** Returns -1 for non-local packages (fall back to stock validation), else 0/3. */
    public static int validateLocal(Context context, String packageName) {
        if (context == null || !isLocalPackageName(context, packageName)) return -1;
        try {
            PackageManager pm = context.getPackageManager();
            int flags = PackageManager.GET_META_DATA
                    | PackageManager.GET_SIGNING_CERTIFICATES
                    | PackageManager.GET_ACTIVITIES;
            PackageInfo info = pm.getPackageInfo(packageName, flags);
            if (info.applicationInfo == null || info.applicationInfo.metaData == null) {
                return reject("missing metadata");
            }
            if (!info.applicationInfo.enabled) return reject("package disabled");
            if (!isSingleApk(info)) return reject("not a single APK");
            if (!hasLocalSigner(info)) return reject("signer mismatch");

            Bundle meta = info.applicationInfo.metaData;
            String runtimeHost = metadataString(meta, META_RUNTIME_HOST);
            if (!context.getPackageName().equals(runtimeHost)) {
                return reject("runtime host mismatch");
            }

            int shellVersion = metadataInt(meta, META_SHELL_APK_VERSION);
            if (shellVersion < MIN_SANE_SHELL_VERSION
                    || shellVersion > MAX_SANE_SHELL_VERSION) {
                return reject("shell version invalid");
            }

            String startUrlRaw = metadataString(meta, META_START_URL);
            ParsedHttpUrl startUrl = parseHttpUrl(startUrlRaw);
            if (startUrl == null) return reject("start URL invalid");

            String scopeRaw = metadataString(meta, META_SCOPE);
            if (!isValidScope(scopeRaw)) return reject("scope invalid");
            ParsedHttpUrl scopeUrl = parseHttpUrl(scopeRaw);
            if (scopeUrl == null || !scopeContainsCanonical(scopeUrl, startUrl)) {
                return reject("start URL outside scope");
            }

            String manifestId = metadataString(meta, META_MANIFEST_ID);
            if (manifestId == null || manifestId.isEmpty()) return reject("manifest ID missing");
            String canonicalStartUrl = startUrl.canonicalString();
            String expectedPackage = WebApkSiteInfo.localPackageName(
                    context.getPackageName(), manifestId, canonicalStartUrl);
            if (!packageName.equals(expectedPackage)) return reject("package name mismatch");

            if (!hasValidLauncherActivity(pm, info, packageName,
                    canonicalStartUrl, scopeUrl)) {
                return reject("launcher activity invalid");
            }
            return 3;
        } catch (Throwable t) {
            Log.w(TAG, "Local WebAPK validation failed for " + packageName, t);
            return 0;
        }
    }

    private static int reject(String reason) {
        Log.d(TAG, "Rejected local WebAPK: " + reason);
        return 0;
    }

    private static String metadataString(Bundle meta, String key) {
        if (meta == null || key == null) return null;
        Object value = meta.get(key);
        return value instanceof String ? (String) value : null;
    }

    private static int metadataInt(Bundle meta, String key) {
        if (meta == null || key == null) return 0;
        Object value = meta.get(key);
        if (value instanceof Integer) return (Integer) value;
        if (value instanceof Long) return ((Long) value).intValue();
        return 0;
    }

    private static boolean hasValidLauncherActivity(PackageManager pm, PackageInfo info,
            String packageName, String startUrl, ParsedHttpUrl scopeUrl) {
        ComponentName component = new ComponentName(packageName, LAUNCHER_ACTIVITY);
        ActivityInfo activity;
        try {
            activity = pm.getActivityInfo(component, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        if (activity == null || !activity.exported || !activity.enabled
                || !packageName.equals(activity.packageName)
                || !LAUNCHER_ACTIVITY.equals(activity.name)) {
            return false;
        }

        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(startUrl));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        intent.addCategory(Intent.CATEGORY_DEFAULT);
        intent.setPackage(packageName);
        List<ResolveInfo> matches;
        try {
            matches = pm.queryIntentActivities(intent, PackageManager.GET_RESOLVED_FILTER);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to query launcher intent filters for " + packageName, t);
            return false;
        }
        if (matches == null || matches.isEmpty()) return false;
        for (ResolveInfo resolveInfo : matches) {
            ActivityInfo matched = resolveInfo.activityInfo;
            if (matched == null || !packageName.equals(matched.packageName)
                    || !LAUNCHER_ACTIVITY.equals(matched.name)
                    || !matched.exported || !matched.enabled) {
                continue;
            }
            IntentFilter filter = resolveInfo.filter;
            if (filter != null && filterMatchesScope(filter, scopeUrl)) return true;
        }
        return false;
    }

    private static boolean filterMatchesScope(IntentFilter filter, ParsedHttpUrl scope) {
        if (!filter.hasAction(Intent.ACTION_VIEW)) return false;
        if (!filter.hasCategory(Intent.CATEGORY_DEFAULT)
                || !filter.hasCategory(Intent.CATEGORY_BROWSABLE)) {
            return false;
        }
        if (filter.countDataTypes() != 0
                || filter.countDataSchemeSpecificParts() != 0
                || filter.countDataSchemes() != 1
                || filter.countDataAuthorities() != 1
                || filter.countDataPaths() != 1) {
            return false;
        }
        if (!scope.scheme.equalsIgnoreCase(filter.getDataScheme(0))) return false;

        IntentFilter.AuthorityEntry authority = filter.getDataAuthority(0);
        if (authority == null) return false;
        if (authority.getPort() != scope.explicitPort) return false;
        String filterHost = authority.getHost();
        String canonicalFilterHost = canonicalizeHostOnly(filterHost);
        if (canonicalFilterHost == null || !canonicalFilterHost.equals(scope.host)) {
            return false;
        }

        PatternMatcher path = filter.getDataPath(0);
        return path != null
                && path.getType() == PatternMatcher.PATTERN_PREFIX
                && scope.pathOrRoot().equals(path.getPath());
    }

    private static String canonicalizeHostOnly(String host) {
        if (host == null || host.isEmpty()) return null;
        String h = host;
        boolean bracketed = h.startsWith("[") && h.endsWith("]");
        if (bracketed) h = h.substring(1, h.length() - 1);
        if (h.indexOf(':') >= 0) {
            try {
                InetAddress addr = InetAddress.getByName(h);
                return addr.getHostAddress().toLowerCase(Locale.ROOT);
            } catch (Throwable t) {
                return null;
            }
        }
        try {
            return IDN.toASCII(h, IDN.USE_STD3_ASCII_RULES)
                    .toLowerCase(Locale.ROOT);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean isValidStartUrl(String value) {
        return parseHttpUrl(value) != null;
    }

    public static boolean isValidScope(String value) {
        if (value == null || value.isEmpty()) return false;
        ParsedHttpUrl parsed = parseHttpUrl(value);
        if (parsed == null) return false;
        if (parsed.rawQuery != null || parsed.rawFragment != null) return false;
        return parsed.rawPath.startsWith("/") && parsed.rawPath.endsWith("/");
    }

    public static boolean scopeContains(String scope, String startUrl) {
        if (!isValidScope(scope)) return false;
        ParsedHttpUrl scopeUrl = parseHttpUrl(scope);
        ParsedHttpUrl start = parseHttpUrl(startUrl);
        if (scopeUrl == null || start == null) return false;
        return scopeContainsCanonical(scopeUrl, start);
    }

    private static boolean scopeContainsCanonical(ParsedHttpUrl scope, ParsedHttpUrl start) {
        if (!scope.scheme.equals(start.scheme)) return false;
        if (!scope.host.equals(start.host)) return false;
        if (scope.effectivePort() != start.effectivePort()) return false;
        String sp = scope.pathOrRoot();
        String tp = start.pathOrRoot();
        if (!sp.startsWith("/") || !sp.endsWith("/")) return false;
        return tp.equals(sp) || tp.startsWith(sp);
    }

    /**
     * Canonicalizes a scope URL by ensuring an absolute path with a trailing slash. Returns null
     * for anything that is not a safe, public HTTP(S) origin/path without query or fragment.
     */
    static String normalizeScope(String value) {
        ParsedHttpUrl parsed = parseHttpUrl(value);
        if (parsed == null || parsed.rawQuery != null || parsed.rawFragment != null) return null;
        String path = parsed.pathOrRoot();
        if (!path.endsWith("/")) path = path + "/";
        return buildCanonical(parsed.scheme, parsed, path, null, null);
    }

    static String canonicalizeUrl(String value) {
        ParsedHttpUrl parsed = parseHttpUrl(value);
        return parsed == null ? null : parsed.canonicalString();
    }

    /** Resolves a relative reference and returns its canonical URL, or null if unsafe/invalid. */
    static String resolveUrl(String baseUrl, String reference) {
        ParsedHttpUrl base = parseHttpUrl(baseUrl);
        if (base == null || reference == null) return null;
        String ref = reference.trim();
        if (ref.isEmpty()) return null;
        try {
            URI resolved = new URI(base.canonicalString()).resolve(new URI(ref));
            ParsedHttpUrl parsed = parseHttpUrl(resolved.toString());
            return parsed == null ? null : parsed.canonicalString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String originOf(String url) {
        ParsedHttpUrl parsed = parseHttpUrl(url);
        if (parsed == null) return null;
        return buildCanonical(parsed.scheme, parsed, "/", null, null);
    }

    /** Default manifest scope: the start URL's directory. */
    static String defaultScope(String url) {
        ParsedHttpUrl parsed = parseHttpUrl(url);
        if (parsed == null) return null;
        String path = parsed.pathOrRoot();
        int slash = path.lastIndexOf('/');
        String dir = slash >= 0 ? path.substring(0, slash + 1) : "/";
        if (dir.isEmpty()) dir = "/";
        return buildCanonical(parsed.scheme, parsed, dir, null, null);
    }

    static final class ParsedHttpUrl {
        final String scheme;
        final String host;
        final boolean ipv6;
        final int explicitPort;
        final String rawPath;
        final String rawQuery;
        final String rawFragment;

        ParsedHttpUrl(String scheme, String host, boolean ipv6, int explicitPort,
                String rawPath, String rawQuery, String rawFragment) {
            this.scheme = scheme;
            this.host = host;
            this.ipv6 = ipv6;
            this.explicitPort = explicitPort;
            this.rawPath = rawPath;
            this.rawQuery = rawQuery;
            this.rawFragment = rawFragment;
        }

        int defaultPort() {
            return "https".equals(scheme) ? 443 : 80;
        }

        int effectivePort() {
            return explicitPort >= 0 ? explicitPort : defaultPort();
        }

        String pathOrRoot() {
            return rawPath.isEmpty() ? "/" : rawPath;
        }

        String authorityHost() {
            return ipv6 ? "[" + host + "]" : host;
        }

        String canonicalString() {
            String path = pathOrRoot();
            int port = -1;
            if (explicitPort >= 0 && explicitPort != defaultPort()) port = explicitPort;
            return buildCanonical(scheme, host, ipv6, port, path, rawQuery, rawFragment);
        }
    }

    private static String buildCanonical(String scheme, ParsedHttpUrl parsed,
            String path, String query, String fragment) {
        int port = parsed.explicitPort;
        if (port == parsed.defaultPort()) port = -1;
        return buildCanonical(scheme, parsed.host, parsed.ipv6, port, path, query, fragment);
    }

    private static String buildCanonical(String scheme, String host, boolean ipv6,
            int port, String path, String query, String fragment) {
        StringBuilder sb = new StringBuilder();
        sb.append(scheme).append("://").append(ipv6 ? "[" + host + "]" : host);
        if (port >= 0) sb.append(':').append(port);
        sb.append(path == null || path.isEmpty() ? "/" : path);
        if (query != null) sb.append('?').append(query);
        if (fragment != null) sb.append('#').append(fragment);
        return sb.toString();
    }

    /**
     * Strict parser for public HTTP(S) URLs. Rejects userinfo, malformed/invalid ports,
     * localhost, private/loopback/link-local/reserved IP literals, dot/traversal path segments,
     * and encoded path separators.
     */
    static ParsedHttpUrl parseHttpUrl(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_URL_LENGTH) return null;
        if (!value.equals(value.trim())) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7f) return null;
        }
        try {
            URI uri = new URI(value);
            if (!uri.isAbsolute() || uri.isOpaque()) return null;
            String scheme = uri.getScheme();
            if (scheme == null) return null;
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!"https".equals(scheme) && !"http".equals(scheme)) return null;
            String rawAuthority = uri.getRawAuthority();
            if (rawAuthority == null || rawAuthority.isEmpty()) return null;
            if (uri.getRawUserInfo() != null || rawAuthority.indexOf('@') >= 0) return null;

            HostAndPort hp = parseAuthority(rawAuthority, scheme);
            if (hp == null || !isPublicHost(hp.host, hp.ipv6)) return null;

            String rawPath = uri.getRawPath();
            if (rawPath == null) rawPath = "";
            if (!rawPath.isEmpty()) {
                if (!rawPath.startsWith("/")) return null;
                if (!isSafePath(rawPath)) return null;
            }
            return new ParsedHttpUrl(scheme, hp.host, hp.ipv6, hp.port,
                    rawPath, uri.getRawQuery(), uri.getRawFragment());
        } catch (Throwable t) {
            return null;
        }
    }

    private static final class HostAndPort {
        final String host;
        final boolean ipv6;
        final int port;
        HostAndPort(String host, boolean ipv6, int port) {
            this.host = host;
            this.ipv6 = ipv6;
            this.port = port;
        }
    }

    private static HostAndPort parseAuthority(String authority, String scheme) {
        String hostPart;
        String portPart = null;
        boolean ipv6 = false;
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            if (close <= 1) return null;
            hostPart = authority.substring(1, close);
            String rest = authority.substring(close + 1);
            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) return null;
                portPart = rest.substring(1);
            }
            if (hostPart.indexOf(':') < 0 || hostPart.indexOf('%') >= 0) return null;
            ipv6 = true;
        } else {
            int firstColon = authority.indexOf(':');
            int lastColon = authority.lastIndexOf(':');
            if (firstColon != lastColon) return null;
            if (lastColon >= 0) {
                hostPart = authority.substring(0, lastColon);
                portPart = authority.substring(lastColon + 1);
            } else {
                hostPart = authority;
            }
        }
        if (hostPart.isEmpty() || hostPart.indexOf('%') >= 0) return null;

        int port = -1;
        if (portPart != null) {
            if (portPart.isEmpty() || portPart.length() > 5) return null;
            for (int i = 0; i < portPart.length(); i++) {
                char c = portPart.charAt(i);
                if (c < '0' || c > '9') return null;
            }
            try {
                port = Integer.parseInt(portPart);
            } catch (NumberFormatException e) {
                return null;
            }
            if (port < 1 || port > 65535) return null;
        } else if ("https".equals(scheme) || "http".equals(scheme)) {
            port = -1;
        }

        if (ipv6) {
            try {
                InetAddress address = InetAddress.getByName(hostPart);
                if (address instanceof Inet4Address) {
                    // IPv4-mapped literals like [::ffff:8.8.8.8] parse as Inet4Address.
                    byte[] v4 = address.getAddress();
                    if (v4 == null || v4.length != 4 || !isPublicIpv4(v4)) return null;
                    return new HostAndPort(address.getHostAddress(), false, port);
                }
                String normalized = address.getHostAddress().toLowerCase(Locale.ROOT);
                return new HostAndPort(normalized, true, port);
            } catch (Throwable t) {
                return null;
            }
        }

        String asciiHost;
        try {
            asciiHost = IDN.toASCII(hostPart, IDN.USE_STD3_ASCII_RULES)
                    .toLowerCase(Locale.ROOT);
        } catch (Throwable t) {
            return null;
        }
        if (asciiHost.endsWith(".")) asciiHost = asciiHost.substring(0, asciiHost.length() - 1);
        if (asciiHost.isEmpty() || asciiHost.length() > 253) return null;
        String[] labels = asciiHost.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return null;
            if (label.charAt(0) == '-' || label.charAt(label.length() - 1) == '-') return null;
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-';
                if (!ok) return null;
            }
        }

        byte[] ipv4 = parseNumericIpv4(asciiHost);
        if (ipv4 != null) {
            if (!isPublicIpv4(ipv4)) return null;
            return new HostAndPort((ipv4[0] & 0xff) + "." + (ipv4[1] & 0xff) + "."
                    + (ipv4[2] & 0xff) + "." + (ipv4[3] & 0xff), false, port);
        }
        if (looksNumericHost(asciiHost)) return null;
        return new HostAndPort(asciiHost, false, port);
    }

    private static boolean looksNumericHost(String host) {
        String[] labels = host.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty()) return false;
            if (label.startsWith("0x")) {
                if (label.length() == 2) return true;
                for (int i = 2; i < label.length(); i++) {
                    char c = label.charAt(i);
                    if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
                }
            } else {
                for (int i = 0; i < label.length(); i++) {
                    char c = label.charAt(i);
                    if (c < '0' || c > '9') return false;
                }
            }
        }
        return true;
    }

    /** inet_aton-like parser for decimal/octal/hex IPv4 literals with 1-4 parts. */
    private static byte[] parseNumericIpv4(String host) {
        if (host.isEmpty() || host.endsWith(".")) return null;
        String[] parts = host.split("\\.", -1);
        if (parts.length < 1 || parts.length > 4) return null;
        long[] values = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.isEmpty()) return null;
            int radix = 10;
            String digits = p;
            if (p.startsWith("0x")) {
                radix = 16;
                digits = p.substring(2);
                if (digits.isEmpty()) return null;
            } else if (p.length() > 1 && p.charAt(0) == '0') {
                radix = 8;
                digits = p.substring(1);
                if (digits.isEmpty()) return null;
            }
            for (int j = 0; j < digits.length(); j++) {
                char c = digits.charAt(j);
                int d;
                if (c >= '0' && c <= '9') d = c - '0';
                else if (c >= 'a' && c <= 'f') d = c - 'a' + 10;
                else return null;
                if (d >= radix) return null;
            }
            try {
                values[i] = Long.parseLong(digits, radix);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        int remaining = 4 - (parts.length - 1);
        long lastLimit = 1L << (8 * remaining);
        for (int i = 0; i < parts.length; i++) {
            long limit = (i == parts.length - 1) ? lastLimit : 256L;
            if (values[i] < 0 || values[i] >= limit) return null;
        }
        long ip = values[parts.length - 1];
        for (int i = 0; i < parts.length - 1; i++) {
            ip |= values[i] << (8 * (3 - i));
        }
        return new byte[] {
                (byte) ((ip >>> 24) & 0xff),
                (byte) ((ip >>> 16) & 0xff),
                (byte) ((ip >>> 8) & 0xff),
                (byte) (ip & 0xff)
        };
    }

    private static boolean isPublicHost(String host, boolean ipv6) {
        if (!ipv6) {
            if (host.equals("localhost") || host.endsWith(".localhost")
                    || host.equals("localhost.localdomain")) {
                return false;
            }
            return true;
        }
        try {
            return isPublicInetAddress(InetAddress.getByName(host));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Resolves {@code host} and returns true only if every returned address is public.
     * Used before opening network connections to limit DNS-based access to internal hosts.
     */
    static boolean hostResolvesToPublicAddresses(String host, boolean ipv6) {
        if (host == null || host.isEmpty()) return false;
        if (ipv6) {
            return isPublicHost(host, true);
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses == null || addresses.length == 0) return false;
            for (InetAddress address : addresses) {
                if (!isPublicInetAddress(address)) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isPublicInetAddress(InetAddress addr) {
        if (addr == null) return false;
        byte[] b = addr.getAddress();
        if (b == null) return false;
        if (b.length == 4) return isPublicIpv4(b);
        if (b.length != 16) return false;
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return false;
        }
        int first = b[0] & 0xff;
        // IPv6 unique-local fc00::/7 and deprecated site-local fec0::/10.
        if ((first & 0xfe) == 0xfc) return false;
        if (first == 0xfe && (b[1] & 0xc0) == 0xc0) return false;
        // IPv4-mapped (::ffff:0:0/96) and legacy IPv4-compatible (::/96) addresses.
        boolean firstTenZero = true;
        for (int i = 0; i < 10; i++) if (b[i] != 0) firstTenZero = false;
        if (firstTenZero && ((b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff)) {
            return isPublicIpv4(new byte[] {b[12], b[13], b[14], b[15]});
        }
        if (firstTenZero && b[10] == 0 && b[11] == 0) return false;
        // 2001:db8::/32 documentation prefix, 2001::/32 Teredo.
        if (first == 0x20 && (b[1] & 0xff) == 0x01) {
            if ((b[2] & 0xff) == 0x0d && (b[3] & 0xff) == 0xb8) return false;
            if ((b[2] & 0xff) == 0x00 && (b[3] & 0xff) == 0x00) return false;
        }
        // 6to4 (2002::/16) embeds an IPv4 address in bytes 2..5.
        if (first == 0x20 && (b[1] & 0xff) == 0x02) {
            return isPublicIpv4(new byte[] {b[2], b[3], b[4], b[5]});
        }
        // NAT64 well-known prefix 64:ff9b::/96 embeds an IPv4 address.
        if (first == 0x00 && (b[1] & 0xff) == 0x64
                && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b) {
            for (int i = 4; i < 12; i++) if (b[i] != 0) return false;
            return isPublicIpv4(new byte[] {b[12], b[13], b[14], b[15]});
        }
        return true;
    }

    private static boolean isPublicIpv4(byte[] b) {
        if (b == null || b.length != 4) return false;
        int a = b[0] & 0xff;
        int c = b[1] & 0xff;
        int d = b[2] & 0xff;
        if (a == 0 || a == 10 || a == 127) return false;
        if (a == 100 && c >= 64 && c <= 127) return false;
        if (a == 169 && c == 254) return false;
        if (a == 172 && c >= 16 && c <= 31) return false;
        if (a == 192 && c == 168) return false;
        if (a == 192 && c == 0 && d == 0) return false;
        if (a == 192 && c == 0 && d == 2) return false;
        if (a == 198 && (c == 18 || c == 19)) return false;
        if (a == 198 && c == 51 && d == 100) return false;
        if (a == 203 && c == 0 && d == 113) return false;
        if (a >= 224) return false;
        return true;
    }

    private static boolean isSafePath(String rawPath) {
        String[] segments = rawPath.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty()) continue;
            String decoded = percentDecodePathSegment(segment);
            if (decoded == null) return false;
            if (decoded.equals(".") || decoded.equals("..")) return false;
            for (int i = 0; i < decoded.length(); i++) {
                char c = decoded.charAt(i);
                if (c == '/' || c == '\\' || c < 0x20 || c == 0x7f) return false;
            }
        }
        return true;
    }

    private static String percentDecodePathSegment(String segment) {
        if (segment.indexOf('%') < 0) return segment;
        byte[] out = new byte[segment.length() * 4];
        int n = 0;
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '%') {
                if (i + 2 >= segment.length()) return null;
                int hi = Character.digit(segment.charAt(i + 1), 16);
                int lo = Character.digit(segment.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) return null;
                out[n++] = (byte) ((hi << 4) | lo);
                i += 2;
            } else {
                byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                if (n + bytes.length > out.length) return null;
                System.arraycopy(bytes, 0, out, n, bytes.length);
                n += bytes.length;
            }
        }
        return new String(out, 0, n, StandardCharsets.UTF_8);
    }
}
